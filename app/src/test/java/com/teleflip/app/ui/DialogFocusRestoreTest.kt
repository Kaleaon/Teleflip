package com.teleflip.app.ui

import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode

private class TestDialog(context: Context) : BaseDialog(context)

@Suppress("LargeClass")
@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class DialogFocusRestoreTest {
    private lateinit var activity: MainActivity

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
    }

    @Test
    fun testPreCaptureFocusPriorToDialogDisplayAndRestoreOnDismiss() {
        val testButton =
            Button(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        mainContainer.addView(testButton)
        testButton.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = TestDialog(activity)
        dialog.show()

        assertEquals("savedFocusView should pre-capture focus prior to dialog window transfer", testButton, activity.savedFocusView)
        assertEquals(1, activity.activeDialogCount)

        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertNull("savedFocusView should be cleared after root dialog dismiss", activity.savedFocusView)
        assertEquals(0, activity.activeDialogCount)
        assertTrue("Trigger view should regain focus after dialog dismissal", testButton.hasFocus())
    }

    @Test
    fun testNestedDialogsPreserveOriginalSavedFocusView() {
        val testButton =
            Button(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        mainContainer.addView(testButton)
        testButton.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog1 = TestDialog(activity)
        dialog1.show()

        assertEquals(testButton, activity.savedFocusView)
        assertEquals(1, activity.activeDialogCount)

        val dialog2 = TestDialog(activity)
        dialog2.show()

        assertEquals("Nested dialog must preserve original saved focus view", testButton, activity.savedFocusView)
        assertEquals(2, activity.activeDialogCount)

        dialog2.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Dismissing nested dialog should maintain original saved focus view", testButton, activity.savedFocusView)
        assertEquals(1, activity.activeDialogCount)

        dialog1.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertNull("Saved focus view should be cleared when all dialogs dismissed", activity.savedFocusView)
        assertEquals(0, activity.activeDialogCount)
        assertTrue("Original focus should be restored after all nested dialogs close", testButton.hasFocus())
    }

    @Test
    fun testDetachedTriggerViewFallsBackGracefully() {
        val fallbackButton =
            Button(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        val testButton =
            Button(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        mainContainer.addView(fallbackButton)
        mainContainer.addView(testButton)
        testButton.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = TestDialog(activity)
        dialog.show()

        assertEquals(testButton, activity.savedFocusView)

        // Detach trigger view while dialog is open
        mainContainer.removeView(testButton)
        shadowOf(Looper.getMainLooper()).idle()

        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertNull("savedFocusView should be cleared", activity.savedFocusView)
        assertEquals(0, activity.activeDialogCount)
        assertFalse("mainContainer must remain non-focusable", mainContainer.isFocusable)
        assertFalse("mainContainer must remain non-focusable in touch mode", mainContainer.isFocusableInTouchMode)
        val focused = currentFocusedView()
        assertNotNull("An interactive view should gain focus when trigger view is detached", focused)
        assertNotEquals("Focus must not rest on mainContainer", mainContainer, focused)
        assertEquals("Interactive fallback view inside mainContainer should gain focus", fallbackButton, focused)
    }

    @Test
    fun testDetachedTriggerOnChatListRestoresSelectedTabOpenSoftkeyAndTabDpad() {
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Screen.CHAT_LIST, activity.currentScreen)

        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        showAndDismissDialogWithDetachedTrigger(mainContainer)

        assertFalse("mainContainer must stay non-focusable on Chat List", mainContainer.isFocusable)
        assertFalse("mainContainer must stay non-focusable in touch mode on Chat List", mainContainer.isFocusableInTouchMode)
        val tabAll = activity.findViewById<View>(R.id.tab_all)
        val tabUnread = activity.findViewById<View>(R.id.tab_unread)
        val statusView = activity.findViewById<View>(R.id.tv_connection_status)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertEquals("Chat List detached trigger should restore focus to selected tab", tabAll, currentFocusedView())
        assertFalse("tv_connection_status must not steal focus on dialog dismiss", statusView.hasFocus())
        assertEquals("Center softkey should read Open after restoring tab focus", "Open", tvCenter.text.toString())

        val handled = dispatchKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("DPAD_RIGHT should be handled on Chat List after dialog dismissal", handled)
        assertEquals("DPAD_RIGHT should switch focus to Unread tab", tabUnread, currentFocusedView())
    }

    @Test
    fun testDetachedTriggerOnConversationRestoresInteractiveFocusAndDpadWorks() {
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        activity.openConversation(testChat(101L, "Alice"))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Screen.CONVERSATION, activity.currentScreen)

        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        showAndDismissDialogWithDetachedTrigger(mainContainer)

        assertFalse("mainContainer must stay non-focusable on Conversation", mainContainer.isFocusable)
        assertFalse("mainContainer must stay non-focusable in touch mode on Conversation", mainContainer.isFocusableInTouchMode)
        val composeInput = activity.findViewById<View>(R.id.et_message_input)
        val sendButton = activity.findViewById<View>(R.id.btn_send)
        assertEquals("Conversation top target should focus compose input when list is empty", composeInput, currentFocusedView())

        val handled = dispatchKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("D-pad right should be handled after dialog dismissal on Conversation", handled)
        assertEquals("D-pad right from empty compose input should move focus to send button", sendButton, currentFocusedView())
    }

    @Test
    fun testDetachedTriggerOnSettingsRestoresInteractiveFocusAndDpadWorks() {
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        invokeNoArg("showSettingsScreen")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Screen.SETTINGS, activity.currentScreen)

        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        showAndDismissDialogWithDetachedTrigger(mainContainer)

        assertFalse("mainContainer must stay non-focusable on Settings", mainContainer.isFocusable)
        assertFalse("mainContainer must stay non-focusable in touch mode on Settings", mainContainer.isFocusableInTouchMode)
        val initialFocus = currentFocusedView()
        assertNotNull("Settings should restore focus to an interactive control", initialFocus)
        assertNotEquals("Focus must not rest on mainContainer on Settings", mainContainer, initialFocus)

        dispatchKeyDown(KeyEvent.KEYCODE_DPAD_DOWN)
        val afterDpad = currentFocusedView()
        assertNotNull("Focus should remain on an interactive Settings control after D-pad down", afterDpad)
        assertNotEquals("D-pad down should advance focus to the next Settings control", initialFocus, afterDpad)
    }

    @Test
    fun testDetachedTriggerOnProfileRestoresInteractiveFocusAndDpadWorks() {
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        invokeWithChat("showProfileScreen", testChat(202L, "Bob"))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Screen.PROFILE, activity.currentScreen)

        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        showAndDismissDialogWithDetachedTrigger(mainContainer)

        assertFalse("mainContainer must stay non-focusable on Profile", mainContainer.isFocusable)
        assertFalse("mainContainer must stay non-focusable in touch mode on Profile", mainContainer.isFocusableInTouchMode)
        val initialFocus = currentFocusedView()
        assertNotNull("Profile should restore focus to an interactive control", initialFocus)
        assertNotEquals("Focus must not rest on mainContainer on Profile", mainContainer, initialFocus)

        dispatchKeyDown(KeyEvent.KEYCODE_DPAD_DOWN)
        val afterDpad = currentFocusedView()
        assertNotNull("Focus should remain on an interactive Profile control after D-pad down", afterDpad)
        assertNotEquals("D-pad down should advance focus to the next Profile control", initialFocus, afterDpad)
    }

    @Test
    fun testDetachedTriggerOnEmptyCallsScreenRestoresTabFocusAndDpadWorks() {
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        activity.showCallsScreen()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Screen.CALLS, activity.currentScreen)

        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        showAndDismissDialogWithDetachedTrigger(mainContainer)

        assertFalse("mainContainer must stay non-focusable on Calls", mainContainer.isFocusable)
        assertFalse("mainContainer must stay non-focusable in touch mode on Calls", mainContainer.isFocusableInTouchMode)
        val tabAll = activity.findViewById<View>(R.id.tab_calls_all)
        val tabMissed = activity.findViewById<View>(R.id.tab_calls_missed)
        assertEquals("Empty Calls screen should restore focus to selected All tab", tabAll, currentFocusedView())

        val handled = dispatchKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("D-pad right should be handled on empty Calls screen after dialog dismissal", handled)
        assertEquals("D-pad right should switch focus to Missed tab", tabMissed, currentFocusedView())
    }

    @Test
    fun testDetachedTriggerWithNoFocusableDescendantsLeavesContainerNonFocusable() {
        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        mainContainer.removeAllViews()
        val detachedButton =
            Button(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        mainContainer.addView(detachedButton)
        detachedButton.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = TestDialog(activity)
        dialog.show()
        mainContainer.removeView(detachedButton)
        shadowOf(Looper.getMainLooper()).idle()

        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("mainContainer must remain non-focusable when no descendants exist", mainContainer.isFocusable)
        assertFalse("mainContainer must remain non-focusable in touch mode when no descendants exist", mainContainer.isFocusableInTouchMode)
        assertFalse("mainContainer must not hold focus when no descendants exist", mainContainer.hasFocus())
    }

    private fun showAndDismissDialogWithDetachedTrigger(mainContainer: FrameLayout) {
        val detachedTrigger =
            Button(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        mainContainer.addView(detachedTrigger)
        // CI #2240: on Profile a pending focus restore can
        // steal focus back to btn_profile_send_msg during the
        // idle, so the dialog saved that instead of the
        // trigger. Re-request until the trigger truly holds
        // focus; the premise assertions below stay as strict.
        for (attempt in 1..3) {
            detachedTrigger.requestFocus()
            shadowOf(Looper.getMainLooper()).idle()
            if (detachedTrigger.hasFocus()) break
        }
        assertTrue("detached trigger must hold focus before dialog", detachedTrigger.hasFocus())

        val dialog = TestDialog(activity)
        dialog.show()
        assertEquals(detachedTrigger, activity.savedFocusView)

        mainContainer.removeView(detachedTrigger)
        shadowOf(Looper.getMainLooper()).idle()

        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(activity.savedFocusView)
        assertEquals(0, activity.activeDialogCount)
    }

    private fun currentFocusedView(): View? = activity.currentFocus ?: activity.window?.decorView?.findFocus()

    private fun dispatchKeyDown(keyCode: Int): Boolean {
        val handled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        shadowOf(Looper.getMainLooper()).idle()
        return handled
    }

    private fun invokeNoArg(methodName: String) {
        val method = MainActivity::class.java.getDeclaredMethod(methodName)
        method.isAccessible = true
        method.invoke(activity)
    }

    private fun invokeWithChat(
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

    @Test
    fun testSearchDialogFocusRestorationLifecycle() {
        val testButton =
            Button(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        mainContainer.addView(testButton)
        testButton.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()

        val tm = mock(TelegramManager::class.java)
        val searchDialog = SearchDialog(activity, tm, {}, { _, _ -> })
        searchDialog.show()

        assertEquals(testButton, activity.savedFocusView)

        searchDialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertNull(activity.savedFocusView)
        assertTrue("SearchDialog dismissal should restore focus to trigger view", testButton.hasFocus())
    }

    @Test
    fun testPromptDialogHidesActivitySoftkeyBarAndRestoresFocusOnDismiss() {
        val testButton =
            Button(activity).apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        mainContainer.addView(testButton)
        testButton.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()

        val softkeyBar = activity.findViewById<View>(R.id.softkey_bar)
        val promptDialog =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Confirm",
                    message = "Proceed with action?",
                    positive = PromptAction("Continue"),
                    negative = PromptAction("Cancel"),
                ),
            )
        promptDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(testButton, activity.savedFocusView)
        assertEquals(1, activity.activeDialogCount)
        assertEquals(View.GONE, softkeyBar.visibility)

        promptDialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertNull(activity.savedFocusView)
        assertEquals(0, activity.activeDialogCount)
        assertEquals(View.VISIBLE, softkeyBar.visibility)
        assertTrue("PromptDialog dismissal should restore focus to trigger view", testButton.hasFocus())
    }

    @Test
    fun testOptionsMenuCenterKeyChainedDialogCancelsRestoreAndPreservesOriginalFocus() {
        var requestFocusCalls = 0
        val events = mutableListOf<Int>()
        val testButton =
            object : Button(activity) {
                override fun requestFocus(
                    direction: Int,
                    previouslyFocusedRect: Rect?,
                ): Boolean {
                    requestFocusCalls++
                    return super.requestFocus(direction, previouslyFocusedRect)
                }

                override fun sendAccessibilityEvent(eventType: Int) {
                    events.add(eventType)
                    super.sendAccessibilityEvent(eventType)
                }
            }.apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        mainContainer.addView(testButton)
        testButton.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(testButton.hasFocus())

        val softkeyBar = activity.findViewById<View>(R.id.softkey_bar)
        var confirmDialog: PromptDialog? = null
        val optionsMenu =
            OptionsMenuDialog(
                activity,
                title = "Actions",
                options =
                    listOf(
                        MenuOption(1, "Delete") {
                            confirmDialog =
                                PromptDialog(
                                    activity,
                                    PromptSpec(
                                        title = "Confirm Delete",
                                        message = "Are you sure?",
                                        positive = PromptAction("Delete"),
                                        negative = PromptAction("Cancel"),
                                    ),
                                ).also { it.show() }
                        },
                    ),
            )
        optionsMenu.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(testButton, activity.savedFocusView)
        assertEquals(1, activity.activeDialogCount)

        testButton.clearFocus()
        requestFocusCalls = 0
        events.clear()

        // Trigger center-key selection: OptionsMenuDialog calls dismiss() synchronously before option.action.invoke()
        assertTrue(optionsMenu.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        optionsMenu.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("OptionsMenuDialog should be dismissed", optionsMenu.isShowing)
        assertNotNull("Confirmation dialog should have opened", confirmDialog)
        assertTrue("Confirmation dialog should be showing", confirmDialog!!.isShowing)
        assertEquals(1, activity.activeDialogCount)
        assertEquals("Chained dialog must inherit original savedFocusView", testButton, activity.savedFocusView)
        assertEquals(View.GONE, softkeyBar.visibility)
        assertEquals("Cancelled restore runnable must not call requestFocus() on underlying view", 0, requestFocusCalls)
        assertFalse(
            "Cancelled restore runnable must not emit TYPE_VIEW_FOCUSED while chained dialog is open, got: $events",
            events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED),
        )

        confirmDialog!!.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, activity.activeDialogCount)
        assertNull(activity.savedFocusView)
        assertEquals(View.VISIBLE, softkeyBar.visibility)
        assertTrue("Original trigger view should regain focus when final dialog closes", testButton.hasFocus())
        assertTrue(
            "Expected TYPE_VIEW_FOCUSED on original trigger view after final dialog dismiss, got: $events",
            events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED),
        )
    }

    @Test
    fun testOptionsMenuNumberShortcutChainedDialogCancelsRestoreAndPreservesOriginalFocus() {
        var requestFocusCalls = 0
        val events = mutableListOf<Int>()
        val testButton =
            object : Button(activity) {
                override fun requestFocus(
                    direction: Int,
                    previouslyFocusedRect: Rect?,
                ): Boolean {
                    requestFocusCalls++
                    return super.requestFocus(direction, previouslyFocusedRect)
                }

                override fun sendAccessibilityEvent(eventType: Int) {
                    events.add(eventType)
                    super.sendAccessibilityEvent(eventType)
                }
            }.apply {
                id = View.generateViewId()
                isFocusable = true
                isFocusableInTouchMode = true
            }
        val mainContainer = activity.findViewById<FrameLayout>(R.id.main_container)
        mainContainer.addView(testButton)
        testButton.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(testButton.hasFocus())

        val softkeyBar = activity.findViewById<View>(R.id.softkey_bar)
        var textDialog: KeypadTextDialog? = null
        val optionsMenu =
            OptionsMenuDialog(
                activity,
                title = "Actions",
                options =
                    listOf(
                        MenuOption(1, "Rename") {
                            textDialog =
                                KeypadTextDialog(
                                    activity,
                                    title = "Rename",
                                    onSubmit = {},
                                ).also { it.show() }
                        },
                    ),
            )
        optionsMenu.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(testButton, activity.savedFocusView)
        assertEquals(1, activity.activeDialogCount)

        testButton.clearFocus()
        requestFocusCalls = 0
        events.clear()

        // Trigger 1-9 number shortcut: OptionsMenuDialog calls dismiss() synchronously before option.action.invoke()
        assertTrue(optionsMenu.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)))
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse("OptionsMenuDialog should be dismissed", optionsMenu.isShowing)
        assertNotNull("Text input dialog should have opened", textDialog)
        assertTrue("Text input dialog should be showing", textDialog!!.isShowing)
        assertEquals(1, activity.activeDialogCount)
        assertEquals("Chained dialog must inherit original savedFocusView", testButton, activity.savedFocusView)
        assertEquals(View.GONE, softkeyBar.visibility)
        assertEquals("Cancelled restore runnable must not call requestFocus() on underlying view", 0, requestFocusCalls)
        assertFalse(
            "Cancelled restore runnable must not emit TYPE_VIEW_FOCUSED while chained dialog is open, got: $events",
            events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED),
        )

        textDialog!!.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, activity.activeDialogCount)
        assertNull(activity.savedFocusView)
        assertEquals(View.VISIBLE, softkeyBar.visibility)
        assertTrue("Original trigger view should regain focus when final dialog closes", testButton.hasFocus())
        assertTrue(
            "Expected TYPE_VIEW_FOCUSED on original trigger view after final dialog dismiss, got: $events",
            events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED),
        )
    }
}
