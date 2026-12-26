package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowToast

@RunWith(AndroidJUnit4::class)
class NewChatDialogTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        ShadowToast.reset()
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun testInitialFocusDefaultsToStartDirectChat() {
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = {},
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val btnDirect = dialog.findViewById<Button>(R.id.btn_start_direct_chat)
        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText

        assertTrue("Direct chat button should have focus initially", btnDirect.hasFocus())
        assertFalse("Input field should not have focus initially", etInput.hasFocus())
    }

    @Test
    fun testSoftkeyBarPresentAndLabelsConfigured() {
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = {},
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertNotNull("Softkey bar should be included", softkeyBar)
        assertNotNull("Left softkey view should be present", tvLeft)
        assertNotNull("Center softkey view should be present", tvCenter)
        assertNotNull("Right softkey view should be present", tvRight)

        assertEquals("", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())
    }

    @Test
    fun testSoftkeyLabelsUpdateOnFocusChange() {
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = {},
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        // Initially btn_start_direct_chat is focused and etInput is empty
        assertEquals("", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        // Add text to input field while button is focused
        etInput.setText("UserQuery")
        assertEquals("Clear Input", tvLeft.text.toString())

        // Focus input field
        etInput.requestFocus()
        assertTrue("Input field should have focus", etInput.hasFocus())
        assertEquals("Clear", tvLeft.text.toString())
        assertEquals("Start", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())
    }

    @Test
    fun testCenterSoftkeyTriggersFocusedActionButton() {
        var openSavedCalled = false
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = { openSavedCalled = true },
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val btnSaved = dialog.findViewById<Button>(R.id.btn_open_saved_messages)
        btnSaved.requestFocus()
        assertTrue(btnSaved.hasFocus())

        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        tvCenter.performClick()

        assertTrue("Open Saved Messages should be called when Center softkey is clicked", openSavedCalled)
        assertFalse("Dialog should be dismissed after action", dialog.isShowing)
    }

    @Test
    fun testNumericShortcutsTriggeredOnLaunch() {
        var openSavedCalled = false
        val blankKeyCodes =
            listOf(
                KeyEvent.KEYCODE_1,
                KeyEvent.KEYCODE_3,
                KeyEvent.KEYCODE_4,
                KeyEvent.KEYCODE_5,
            )

        for (keyCode in blankKeyCodes) {
            var callbackInvoked = false
            val dialog =
                NewChatDialog(
                    context = context,
                    onStartChatByQuery = { callbackInvoked = true },
                    onOpenSavedMessages = {},
                    onCreateGroup = { callbackInvoked = true },
                    onCreateChannel = { callbackInvoked = true },
                    onStartSecretChat = { callbackInvoked = true },
                )
            dialog.show()
            val liv = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input)
            val handled = dialog.onKeyDown(keyCode, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))

            assertTrue("Shortcut $keyCode should be handled on launch", handled)
            assertFalse("Callback must not fire when input is blank for key $keyCode", callbackInvoked)
            assertTrue("Dialog should remain open for blank input on key $keyCode", dialog.isShowing)
            assertTrue("Input should receive focus on blank submission for key $keyCode", liv.editText.hasFocus())
            assertNotNull("Input error should be set on blank submission for key $keyCode", liv.editText.error)
            assertEquals(View.VISIBLE, liv.errorView.visibility)
            assertNull("Duplicate Toast should not be shown on blank submission for key $keyCode", ShadowToast.getLatestToast())
            dialog.dismiss()
        }

        // Key 2 -> Open saved messages (proceeds without input)
        val dialog2 =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = { openSavedCalled = true },
                onCreateGroup = {},
                onCreateChannel = {},
                onStartSecretChat = {},
            )
        dialog2.show()
        val handled2 = dialog2.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertTrue("Shortcut 2 should be handled on launch", handled2)
        assertTrue("Saved messages should be opened", openSavedCalled)
        assertFalse("Dialog should be dismissed after action 2", dialog2.isShowing)
    }

    @Test
    fun testDpadRightDelegatesToSuperWhenInputHasFocus() {
        var startChatCalled = false
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = { startChatCalled = true },
                onOpenSavedMessages = {},
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText
        etInput.requestFocus()
        assertTrue("Input should have focus when requested", etInput.hasFocus())

        val dpadRightEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, dpadRightEvent)

        assertFalse("KEYCODE_DPAD_RIGHT should not be consumed as an input key when input has focus", handled)
        assertFalse("Start chat should not be triggered by DPAD_RIGHT", startChatCalled)
    }

    @Test
    fun testInputKeysHandledWhenInputHasFocus() {
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = {},
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText
        etInput.requestFocus()
        assertTrue("Input should have focus when requested", etInput.hasFocus())

        val inputKeys =
            listOf(
                KeyEvent.KEYCODE_0,
                KeyEvent.KEYCODE_1,
                KeyEvent.KEYCODE_2,
                KeyEvent.KEYCODE_3,
                KeyEvent.KEYCODE_4,
                KeyEvent.KEYCODE_5,
                KeyEvent.KEYCODE_6,
                KeyEvent.KEYCODE_7,
                KeyEvent.KEYCODE_8,
                KeyEvent.KEYCODE_9,
                KeyEvent.KEYCODE_STAR,
                KeyEvent.KEYCODE_POUND,
                KeyEvent.KEYCODE_DEL,
            )

        for (keyCode in inputKeys) {
            val downHandled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            val upHandled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            assertTrue("Keycode $keyCode ACTION_DOWN should be handled as input key when input has focus", downHandled)
            assertTrue("Keycode $keyCode ACTION_UP should be handled as input key when input has focus", upHandled)
        }
    }

    @Test
    fun testShortcutKeysTriggeredWhenInputLosesFocus() {
        var directQuery: String? = null
        var openSavedCalled = false
        var groupTitle: String? = null
        var channelTitle: String? = null
        var secretQuery: String? = null

        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = { directQuery = it },
                onOpenSavedMessages = { openSavedCalled = true },
                onCreateGroup = { groupTitle = it },
                onCreateChannel = { channelTitle = it },
                onStartSecretChat = { secretQuery = it },
            )
        dialog.show()

        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText
        etInput.setText("  @alice  ")
        etInput.requestFocus()
        etInput.clearFocus()
        assertFalse("Input focus cleared", etInput.hasFocus())

        val key1Event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)
        val handled1 = dialog.onKeyDown(KeyEvent.KEYCODE_1, key1Event)
        assertTrue("Shortcut 1 should be handled", handled1)
        assertEquals("@alice", directQuery)
        assertFalse("Dialog should be dismissed after action", dialog.isShowing)

        dialog.show()
        etInput.setText("")
        etInput.clearFocus()

        val key2Event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)
        val handled2 = dialog.onKeyDown(KeyEvent.KEYCODE_2, key2Event)
        assertTrue("Shortcut 2 should be handled", handled2)
        assertTrue(openSavedCalled)

        dialog.show()
        etInput.setText("  My Group  ")
        etInput.clearFocus()

        val key3Event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)
        val handled3 = dialog.onKeyDown(KeyEvent.KEYCODE_3, key3Event)
        assertTrue("Shortcut 3 should be handled", handled3)
        assertEquals("My Group", groupTitle)

        dialog.show()
        etInput.setText("  My Channel  ")
        etInput.clearFocus()

        val key4Event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)
        val handled4 = dialog.onKeyDown(KeyEvent.KEYCODE_4, key4Event)
        assertTrue("Shortcut 4 should be handled", handled4)
        assertEquals("My Channel", channelTitle)

        dialog.show()
        etInput.setText("  @bob  ")
        etInput.clearFocus()

        val key5Event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)
        val handled5 = dialog.onKeyDown(KeyEvent.KEYCODE_5, key5Event)
        assertTrue("Shortcut 5 should be handled", handled5)
        assertEquals("@bob", secretQuery)
    }

    @Test
    fun testSoftLeftClearsInputText() {
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = {},
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val etInput = dialog.findViewById<com.teleflip.app.ui.LabeledInputView>(R.id.liv_new_chat_input).editText
        etInput.setText("Test Query")

        val softLeftEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_SOFT_LEFT, softLeftEvent)

        assertTrue(handled)
        assertEquals("", etInput.text.toString())
    }

    @Test
    fun testSoftLeftClickClearsInputText() {
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = {},
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText
        etInput.setText("Sample Query")

        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        tvLeft.performClick()

        assertEquals("", etInput.text.toString())
    }

    @Test
    fun testSoftCenterSelectTriggersFocusedButton() {
        var openSavedCalled = false
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = { openSavedCalled = true },
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val btnSaved = dialog.findViewById<Button>(R.id.btn_open_saved_messages)
        btnSaved.requestFocus()
        assertTrue(btnSaved.hasFocus())

        val centerEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, centerEvent)

        assertTrue("Center key should be handled", handled)
        assertTrue("Saved messages should be opened", openSavedCalled)
        assertFalse("Dialog should be dismissed", dialog.isShowing)
    }

    @Test
    fun testSoftCenterClickTriggersFocusedAction() {
        var directQuery: String? = null
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = { directQuery = it },
                onOpenSavedMessages = {},
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText
        etInput.setText("alice")

        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        tvCenter.performClick()

        assertEquals("alice", directQuery)
        assertFalse("Dialog should be dismissed", dialog.isShowing)
    }

    @Test
    fun testSoftRightAndBackDismissDialog() {
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = {},
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()
        assertTrue(dialog.isShowing)

        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
        tvRight.performClick()
        assertFalse("Dialog should be dismissed by right softkey click", dialog.isShowing)

        dialog.show()
        assertTrue(dialog.isShowing)

        val rskEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_SOFT_RIGHT, rskEvent)
        assertTrue(handled)
        assertFalse("Dialog should be dismissed by right softkey keycode", dialog.isShowing)
    }

    @Test
    fun testMovingFocusToInputRestoresMultiTapTextEntry() {
        var openSavedCalled = false
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = { openSavedCalled = true },
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val btnDirect = dialog.findViewById<Button>(R.id.btn_start_direct_chat)
        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText

        assertTrue(btnDirect.hasFocus())
        assertFalse(etInput.hasFocus())

        // Move focus to input
        etInput.requestFocus()
        assertTrue(etInput.hasFocus())

        // Press key 2 (which is shortcut for Saved Messages when button is focused)
        assertTrue(
            "Key 2 ACTION_DOWN should be consumed by keypad input engine",
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)),
        )
        assertTrue(
            "Key 2 ACTION_UP should be consumed by keypad input engine",
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)),
        )
        assertFalse("Shortcut for saved messages must not be triggered when input has focus", openSavedCalled)
        assertTrue("Input should contain text from multi-tap engine", etInput.text.isNotEmpty())
    }

    @Test
    fun testButtonClicksWithBlankOrWhitespaceInputKeepDialogOpenAndShowFeedback() {
        var directCalled = false
        var groupCalled = false
        var channelCalled = false
        var secretCalled = false
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = { directCalled = true },
                onOpenSavedMessages = {},
                onCreateGroup = { groupCalled = true },
                onCreateChannel = { channelCalled = true },
                onStartSecretChat = { secretCalled = true },
            )
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input)
        val etInput = livInput.editText
        val buttons =
            listOf(
                dialog.findViewById<Button>(R.id.btn_start_direct_chat),
                dialog.findViewById<Button>(R.id.btn_create_group),
                dialog.findViewById<Button>(R.id.btn_create_channel),
                dialog.findViewById<Button>(R.id.btn_start_secret_chat),
            )

        for (btn in buttons) {
            etInput.setText("   ")
            btn.requestFocus()
            btn.performClick()

            assertTrue("Dialog should stay open for blank input on ${btn.id}", dialog.isShowing)
            assertTrue("Input should be focused after blank submission on ${btn.id}", etInput.hasFocus())
            assertNotNull("EditText error should be set after blank submission on ${btn.id}", etInput.error)
            assertEquals(View.VISIBLE, livInput.errorView.visibility)
            assertNull("Duplicate Toast should not be displayed after blank submission on ${btn.id}", ShadowToast.getLatestToast())
        }

        assertFalse("Direct chat callback must not fire for blank input", directCalled)
        assertFalse("Group callback must not fire for blank input", groupCalled)
        assertFalse("Channel callback must not fire for blank input", channelCalled)
        assertFalse("Secret chat callback must not fire for blank input", secretCalled)

        // Typing text clears the inline and EditText error state
        etInput.setText("valid")
        assertNull("EditText error should clear when text changes", etInput.error)
        assertEquals(View.GONE, livInput.errorView.visibility)
        dialog.dismiss()
    }

    @Test
    fun testButtonClicksWithValidInputTrimAndDismiss() {
        var directQuery: String? = null
        var groupTitle: String? = null
        var channelTitle: String? = null
        var secretQuery: String? = null

        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = { directQuery = it },
                onOpenSavedMessages = {},
                onCreateGroup = { groupTitle = it },
                onCreateChannel = { channelTitle = it },
                onStartSecretChat = { secretQuery = it },
            )
        dialog.show()
        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText

        etInput.setText("  @direct  ")
        dialog.findViewById<Button>(R.id.btn_start_direct_chat).performClick()
        assertEquals("@direct", directQuery)
        assertFalse(dialog.isShowing)

        dialog.show()
        etInput.setText("  Group Name  ")
        dialog.findViewById<Button>(R.id.btn_create_group).performClick()
        assertEquals("Group Name", groupTitle)
        assertFalse(dialog.isShowing)

        dialog.show()
        etInput.setText("  Channel Name  ")
        dialog.findViewById<Button>(R.id.btn_create_channel).performClick()
        assertEquals("Channel Name", channelTitle)
        assertFalse(dialog.isShowing)

        dialog.show()
        etInput.setText("  +15551234567  ")
        dialog.findViewById<Button>(R.id.btn_start_secret_chat).performClick()
        assertEquals("+15551234567", secretQuery)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testSavedMessagesButtonProceedsWithBlankInput() {
        var openSavedCalled = false
        val dialog =
            NewChatDialog(
                context = context,
                onStartChatByQuery = {},
                onOpenSavedMessages = { openSavedCalled = true },
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val etInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText
        etInput.setText("")

        dialog.findViewById<Button>(R.id.btn_open_saved_messages).performClick()
        assertTrue("Saved messages should open even when input is blank", openSavedCalled)
        assertFalse("Dialog should dismiss after opening Saved Messages", dialog.isShowing)
    }

    @Test
    fun testModeBadgeVisibleUpdatesOnPoundAndFocusLossCommitsInput() {
        val dialog =
            NewChatDialog(
                context = context,
                timeoutMs = 5000L,
                onStartChatByQuery = {},
                onOpenSavedMessages = {},
                onCreateGroup = {},
                onCreateChannel = {},
            )
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input)
        val btnDirect = dialog.findViewById<Button>(R.id.btn_start_direct_chat)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        assertEquals(View.VISIBLE, livInput.modeView.visibility)
        assertEquals("[#] Abc", livInput.modeView.text.toString())

        livInput.requestFocus()
        assertTrue(livInput.editText.hasFocus())
        assertEquals("Start", tvCenter.text.toString())

        // Press # to switch from Abc -> abc
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertEquals("[#] abc", livInput.modeView.text.toString())

        // Type key 2 ('a', pending), lose focus to btnDirect, then refocus and press key 2 again.
        // Because focus loss committed 'a', the next key 2 must append 'a' -> "aa" instead of cycling to 'b'.
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("a", livInput.editText.text.toString())

        btnDirect.requestFocus()
        assertTrue(btnDirect.hasFocus())
        assertEquals("Select", tvCenter.text.toString())

        livInput.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("aa", livInput.editText.text.toString())

        dialog.dismiss()
    }

    @Test
    fun testWindowSizingAndWeightedScrollLayoutPinSoftkeys() {
        val dialog = createNewChatDialog(context)
        dialog.show()
        assertWindowSizingAndWeightedScrollLayout(dialog)
        dialog.dismiss()
    }

    @Test
    fun testQvga240x320MeasurePassKeepsSoftkeysPinnedAndScrollsOnValidationError() {
        var openSavedCalled = false
        val dialog = createNewChatDialog(context, onOpenSavedMessages = { openSavedCalled = true })
        dialog.show()
        assertQvga240x320LayoutAndValidationScroll(dialog) { openSavedCalled }
    }
}

private fun createNewChatDialog(
    context: Application,
    onOpenSavedMessages: () -> Unit = {},
): NewChatDialog =
    NewChatDialog(
        context = context,
        onStartChatByQuery = {},
        onOpenSavedMessages = onOpenSavedMessages,
        onCreateGroup = {},
        onCreateChannel = {},
        onStartSecretChat = {},
    )

private fun assertWindowSizingAndWeightedScrollLayout(dialog: NewChatDialog) {
    assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, dialog.window?.attributes?.width)
    assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, dialog.window?.attributes?.height)

    val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_new_chat)
    val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)
    assertNotNull("Expected scroll_new_chat ScrollView", scrollView)
    assertNotNull("Expected softkey_bar outside scroll view", softkeyBar)

    val scrollParams = scrollView.layoutParams as LinearLayout.LayoutParams
    assertEquals(0, scrollParams.height)
    assertEquals(1f, scrollParams.weight, 0.001f)
    assertTrue("Expected fillViewport=true on scroll_new_chat", scrollView.isFillViewport)
    assertTrue(
        "scroll_new_chat must allow descendant focus for input and buttons",
        scrollView.descendantFocusability != ViewGroup.FOCUS_BLOCK_DESCENDANTS,
    )

    val root = scrollView.parent as LinearLayout
    assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, root.layoutParams.height)
    assertEquals("softkey_bar must be pinned outside scroll_new_chat", root, softkeyBar.parent)
    assertNull("softkey_bar must not be inside scroll_new_chat", scrollView.findViewById<View>(R.id.softkey_bar))

    val expectedInsideScroll =
        listOf(
            R.id.tv_new_chat_title,
            R.id.liv_new_chat_input,
            R.id.btn_start_direct_chat,
            R.id.btn_open_saved_messages,
            R.id.btn_create_group,
            R.id.btn_create_channel,
            R.id.btn_start_secret_chat,
            R.id.btn_cancel_new_chat,
        )
    expectedInsideScroll.forEach { id ->
        assertNotNull("Expected view $id inside scroll_new_chat", scrollView.findViewById<View>(id))
    }
}

private fun assertQvga240x320LayoutAndValidationScroll(
    dialog: NewChatDialog,
    wasSavedMessagesOpened: () -> Boolean,
) {
    val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_new_chat)
    val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)
    val root = scrollView.parent as LinearLayout
    val widthSpec = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY)
    val heightSpec = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY)
    root.measure(widthSpec, heightSpec)
    root.layout(0, 0, 240, 320)

    val scrollChild = scrollView.getChildAt(0)
    assertEquals(320, root.height)
    assertTrue("Softkey bar should stay visible within 320px height", softkeyBar.bottom == 320 && softkeyBar.top < 320)
    assertEquals("ScrollView should end directly above softkey bar", softkeyBar.top, scrollView.bottom)
    assertTrue(
        "Dialog body (${scrollChild.height}px) should exceed 240x320 viewport (${scrollView.height}px)",
        scrollChild.height > scrollView.height,
    )

    val btnDirect = dialog.findViewById<Button>(R.id.btn_start_direct_chat)
    val btnSecret = dialog.findViewById<Button>(R.id.btn_start_secret_chat)
    val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_new_chat_input)
    val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
    assertTrue(btnDirect.hasFocus())
    assertEquals("Select", tvCenter.text.toString())

    scrollView.scrollTo(0, scrollChild.height - scrollView.height)
    assertTrue("Expected scroll_new_chat to be scrolled down", scrollView.scrollY > 0)
    btnSecret.requestFocus()
    btnSecret.performClick()

    assertTrue("Dialog should remain open on blank submission", dialog.isShowing)
    assertTrue("Input should be focused on validation error", livInput.editText.hasFocus())
    assertEquals(View.VISIBLE, livInput.errorView.visibility)
    assertEquals("scroll_new_chat should scroll upward so input and error remain visible", 0, scrollView.scrollY)
    assertEquals("Start", tvCenter.text.toString())

    btnDirect.requestFocus()
    assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
    assertTrue(wasSavedMessagesOpened())
    assertFalse(dialog.isShowing)
}
