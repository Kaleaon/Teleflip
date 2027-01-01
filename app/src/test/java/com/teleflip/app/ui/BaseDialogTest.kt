package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class BaseDialogTest {
    private class TestDialogWithSoftkeys(context: Context) : BaseDialog(context) {
        var leftClicked = false
        var rightClicked = false

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(R.layout.dialog_symbols)
            setupSoftkeys(
                left = "Option",
                center = "Select",
                right = "Close",
                onLeft = { leftClicked = true },
                onRight = { rightClicked = true },
            )
        }

        public fun checkIsBackOrRightSoftKey(keyCode: Int): Boolean = isBackOrRightSoftKey(keyCode)

        public fun checkIsSoftLeftKey(keyCode: Int): Boolean = isSoftLeftKey(keyCode)

        public fun checkIsSoftRightKey(keyCode: Int): Boolean = isSoftRightKey(keyCode)

        public fun checkIsCenterKey(keyCode: Int): Boolean = isCenterKey(keyCode)
    }

    private class TestDialogWithoutSoftkeys(context: Context) : BaseDialog(context) {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val tv = TextView(context)
            setContentView(tv)
            setupSoftkeys(left = "Left", center = "Center", right = "Right")
        }
    }

    private class TestDialogWithKeypad(context: Context) : BaseDialog(context) {
        lateinit var editText: EditText
        lateinit var modeView: TextView
        lateinit var button: Button
        lateinit var engine: KeypadInputEngine
        var symbolRequestedCount = 0
        var leftSoftkeyClicked = false
        var rightSoftkeyClicked = false

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val container =
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                }
            modeView = TextView(context)
            editText =
                EditText(context).apply {
                    isFocusable = true
                    isFocusableInTouchMode = true
                }
            button =
                Button(context).apply {
                    text = "Action"
                    isFocusable = true
                    isFocusableInTouchMode = true
                }
            val tvLeft = TextView(context).apply { id = R.id.tv_softkey_left }
            val tvCenter = TextView(context).apply { id = R.id.tv_softkey_center }
            val tvRight = TextView(context).apply { id = R.id.tv_softkey_right }
            container.addView(modeView)
            container.addView(editText)
            container.addView(button)
            container.addView(tvLeft)
            container.addView(tvCenter)
            container.addView(tvRight)
            setContentView(container)

            engine =
                KeypadInputEngine(
                    editText = editText,
                    modeIndicator = modeView,
                    timeoutMs = 5000L,
                    onSymbolRequested = { symbolRequestedCount++ },
                )
            registerKeypadInput(editText, engine)
            setupSoftkeys(
                left = "Left",
                center = "Center",
                right = "Right",
                onLeft = { leftSoftkeyClicked = true },
                onRight = { rightSoftkeyClicked = true },
            )
            editText.requestFocus()
        }
    }

    @Test
    fun testIsBackOrRightSoftKeyDelegatesToSoftkeyUtils() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val dialog = TestDialogWithSoftkeys(context)

        assertTrue(dialog.checkIsBackOrRightSoftKey(KeyEvent.KEYCODE_BACK))
        assertTrue(dialog.checkIsBackOrRightSoftKey(KeyEvent.KEYCODE_SOFT_RIGHT))

        // Vendor keycodes defined in SoftkeyUtils
        for (code in listOf(229, 230, 61, 158)) {
            assertTrue("Keycode $code should return true for isBackOrRightSoftKey", dialog.checkIsBackOrRightSoftKey(code))
        }

        // Keycodes not in back/soft right set
        assertFalse(dialog.checkIsBackOrRightSoftKey(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(dialog.checkIsBackOrRightSoftKey(KeyEvent.KEYCODE_A))
    }

    @Test
    fun testSetupSoftkeysBindsViewsAndHandlers() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val dialog = TestDialogWithSoftkeys(context)
        dialog.show()

        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertNotNull(tvLeft)
        assertNotNull(tvCenter)
        assertNotNull(tvRight)

        assertEquals("Option", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Close", tvRight.text.toString())

        tvLeft.performClick()
        assertTrue(dialog.leftClicked)

        tvRight.performClick()
        assertTrue(dialog.rightClicked)

        dialog.dismiss()
    }

    @Test
    fun testSafeHandlingWhenLayoutLacksSoftkeys() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val dialog = TestDialogWithoutSoftkeys(context)
        dialog.show()

        // Does not throw NullPointerException
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        assertNull(tvLeft)

        dialog.dismiss()
    }

    @Test
    fun testDispatchKeyEventRoutesKeypadInputAndConsumesActionUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val dialog = TestDialogWithKeypad(context)
        dialog.show()

        assertTrue(dialog.editText.hasFocus())

        // Multi-tap 2 (DOWN + UP) -> "A", then 2 again -> "B"
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("A", dialog.editText.text.toString())
        assertTrue(dialog.engine.hasPendingInput)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("B", dialog.editText.text.toString())

        // Pending DPAD_RIGHT commits and is consumed
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertFalse(dialog.engine.hasPendingInput)

        // POUND switches mode (DOWN + UP)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertEquals("[#] abc", dialog.modeView.text.toString())

        // STAR triggers symbol picker callback (DOWN + UP)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR)))
        assertEquals(1, dialog.symbolRequestedCount)

        // DEL deletes character (DOWN + UP)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL)))
        assertEquals("", dialog.editText.text.toString())

        dialog.dismiss()
    }

    @Test
    fun testDispatchKeyEventDoesNotInterceptWhenNonEditTextFocused() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val dialog = TestDialogWithKeypad(context)
        dialog.show()

        dialog.button.requestFocus()
        assertTrue(dialog.button.hasFocus())

        assertFalse(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("", dialog.editText.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testSoftkeyPriorityAndAutoCommitOnDismissAndBack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val dialog = TestDialogWithKeypad(context)
        dialog.show()

        // Softkeys take priority before keypad or super
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertTrue(dialog.leftSoftkeyClicked)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertTrue(dialog.rightSoftkeyClicked)

        // Pending input auto-commits on dismiss()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.engine.hasPendingInput)
        dialog.dismiss()
        assertFalse(dialog.engine.hasPendingInput)
        assertEquals("A", dialog.editText.text.toString())

        // Pending input auto-commits on KEYCODE_BACK
        val dialog2 = TestDialogWithKeypad(context)
        dialog2.show()
        assertTrue(dialog2.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)))
        assertTrue(dialog2.engine.hasPendingInput)
        assertTrue(dialog2.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertFalse(dialog2.engine.hasPendingInput)
        assertFalse(dialog2.isShowing)
    }

    @Test
    fun testDispatchKeyEventSwallowsBackRepeatsAndActionUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        var backCount = 0
        val dialog =
            object : BaseDialog(context) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContentView(R.layout.dialog_symbols)
                    setupSoftkeys(left = "Opt", right = "Back")
                }

                override fun handleBackPress() {
                    backCount++
                }
            }
        dialog.show()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 1)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0)))
        assertEquals(1, backCount)

        // Unbound Soft Left (MENU), Soft Right (vendor 61), and Call are swallowed on DOWN, repeat, and UP
        for (code in listOf(KeyEvent.KEYCODE_MENU, 61, KeyEvent.KEYCODE_CALL)) {
            assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 0)))
            assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 1)))
            assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, code, 0)))
        }

        dialog.dismiss()
    }

    @Test
    fun testOnBackPressedDispatcherCommitsKeypadAndInvokesHandleBackPress() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val dialog = TestDialogWithKeypad(context)
        dialog.show()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)))
        assertTrue(dialog.engine.hasPendingInput)

        dialog.onBackPressedDispatcher.onBackPressed()
        assertFalse(dialog.engine.hasPendingInput)
        assertEquals("D", dialog.editText.text.toString())
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testDefaultHandleBackPressRespectsCancelableAndSurvivesReshow() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        var backCount = 0
        val nonCancelableDialog =
            object : BaseDialog(context) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContentView(TextView(context))
                }
            }
        nonCancelableDialog.setCancelable(false)
        nonCancelableDialog.show()
        nonCancelableDialog.onBackPressedDispatcher.onBackPressed()
        assertTrue("Non-cancelable dialog should stay showing on back", nonCancelableDialog.isShowing)
        nonCancelableDialog.dismiss()

        val reshowDialog =
            object : BaseDialog(context) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    setContentView(TextView(context))
                }

                override fun handleBackPress() {
                    backCount++
                    dismiss()
                }
            }
        reshowDialog.show()
        reshowDialog.onBackPressedDispatcher.onBackPressed()
        assertEquals(1, backCount)
        assertFalse(reshowDialog.isShowing)

        reshowDialog.show()
        reshowDialog.onBackPressedDispatcher.onBackPressed()
        assertEquals(2, backCount)
        assertFalse(reshowDialog.isShowing)
    }

    private class TestDialogWithScroll(
        context: Context,
        private val requestInitialFocus: Boolean,
        private val withEntryButton: Boolean,
    ) : BaseDialog(context) {
        lateinit var scrollView: ScrollView
        lateinit var contentText: TextView
        var actionButton: Button? = null

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val root =
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                }
            scrollView = ScrollView(context)
            contentText =
                TextView(context).apply {
                    text = "Scrollable line\n".repeat(30)
                }
            scrollView.addView(contentText)
            root.addView(scrollView)
            if (withEntryButton) {
                actionButton =
                    Button(context).apply {
                        text = "Cancel"
                        isFocusable = true
                        isFocusableInTouchMode = true
                    }
                root.addView(actionButton)
            }
            setContentView(root)
            registerDpadScroll(
                scrollView = scrollView,
                requestInitialFocus = requestInitialFocus,
                entryFocusView = if (withEntryButton) ({ actionButton }) else null,
            )
            if (!requestInitialFocus) {
                actionButton?.requestFocus()
            }
        }

        fun resetScrollPosition() {
            resetDpadScroll()
        }
    }

    @Test
    fun testRegisterDpadScrollScrollsAndResetsPosition() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val dialog = TestDialogWithScroll(context, requestInitialFocus = true, withEntryButton = false)
        dialog.show()

        dialog.scrollView.layout(0, 0, 240, 180)
        dialog.contentText.layout(0, 0, 240, 600)
        assertTrue(dialog.scrollView.isFocused)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected ScrollView to scroll down", dialog.scrollView.scrollY > 0)

        dialog.resetScrollPosition()
        assertEquals(0, dialog.scrollView.scrollY)
        dialog.dismiss()
    }

    @Test
    fun testRegisterDpadScrollBoundaryHandoffBetweenEntryViewAndScrollView() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val dialog = TestDialogWithScroll(context, requestInitialFocus = false, withEntryButton = true)
        dialog.show()

        val button = dialog.actionButton!!
        dialog.scrollView.layout(0, 0, 240, 180)
        dialog.contentText.layout(0, 0, 240, 600)
        assertTrue(button.isFocused)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("D-pad Up from entry button should focus overflowing ScrollView", dialog.scrollView.isFocused)

        val maxScroll = dialog.contentText.height - dialog.scrollView.height
        dialog.scrollView.scrollTo(0, maxScroll)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("D-pad Down at bottom should return focus to entry button", button.isFocused)
        dialog.dismiss()
    }

    @Test
    fun testShowSingleInstanceUnregistersDialogWhenShowThrows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val key = "test-single-instance-failure"
        val dialog =
            object : BaseDialog(context) {
                override fun show() {
                    throw IllegalStateException("Simulated BadTokenException")
                }

                override fun isShowing(): Boolean = true
            }

        var caught: IllegalStateException? = null
        try {
            dialog.showSingleInstance(key)
        } catch (e: IllegalStateException) {
            caught = e
        }

        assertNotNull("Expected show() exception to be rethrown", caught)
        assertNull("Failed showSingleInstance must unregister dialog", BaseDialog.dialogForKey(key))
    }

    @Test
    fun testShowSingleInstanceReshowUnregistersDialogWhenShowThrows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val key = "test-single-instance-reshow-failure"
        var isShowingChecks = 0
        val dialog =
            object : BaseDialog(context) {
                override fun show() {
                    throw IllegalStateException("Simulated BadTokenException on reshow")
                }

                override fun isShowing(): Boolean {
                    isShowingChecks++
                    // First call inside dialogForKey returns true (matching existing === this),
                    // second call inside showSingleInstance returns false (triggering reshow),
                    // subsequent calls return true so dialogForKey would return it if still registered.
                    return isShowingChecks != 2
                }
            }

        BaseDialog.registerKey(key, dialog)

        var caught: IllegalStateException? = null
        try {
            dialog.showSingleInstance(key)
        } catch (e: IllegalStateException) {
            caught = e
        }

        assertNotNull("Expected reshow exception to be rethrown", caught)
        assertNull("Failed reshow must unregister dialog", BaseDialog.dialogForKey(key))
    }

    @Test
    fun testShowIfKeyNotShowingUnregistersDialogWhenShowThrows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.setTheme(R.style.Theme_TeleFlip)
        val key = "test-if-key-not-showing-failure"
        val dialog =
            object : BaseDialog(context) {
                override fun show() {
                    throw IllegalStateException("Simulated BadTokenException")
                }

                override fun isShowing(): Boolean = true
            }

        var caught: IllegalStateException? = null
        try {
            dialog.showIfKeyNotShowing(key)
        } catch (e: IllegalStateException) {
            caught = e
        }

        assertNotNull("Expected show() exception to be rethrown", caught)
        assertNull("Failed showIfKeyNotShowing must unregister dialog", BaseDialog.dialogForKey(key))
    }
}
