package com.teleflip.app.security

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.ui.DestructiveActionDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PasscodeLockTouchAndRecoveryTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val testDispatcher = UnconfinedTestDispatcher()
        PasscodeManager.defaultDispatcher = testDispatcher
        PasscodeManager.ioDispatcher = testDispatcher
        CredentialStore.clearCacheForTesting()
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        PasscodeManager.defaultDispatcher = Dispatchers.Default
        PasscodeManager.ioDispatcher = Dispatchers.IO
        CredentialStore.clearCacheForTesting()
    }

    @Test
    fun testLeftSoftkeyForgotOpensBaseDialogAndConfirmDisablesPasscode() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("Forgot", tvLeft.text.toString())
        val expectedIdleCenter = if (PasscodeManager.canAuthenticate(activity)) "Bio" else ""
        assertEquals(expectedIdleCenter, tvCenter.text.toString())
        assertEquals("Clear", tvRight.text.toString())

        // Press physical left softkey to open recovery modal
        val handled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertTrue("Left softkey should be consumed on lock screen", handled)
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? DestructiveActionDialog
        assertNotNull("DestructiveActionDialog should open on LSK press", dialog)
        assertTrue("Recovery dialog should be showing", dialog!!.isShowing)
        assertEquals(
            "Activity softkey bar should hide while BaseDialog is showing",
            View.GONE,
            activity.findViewById<View>(R.id.softkey_bar).visibility,
        )

        val btnCancel = dialog.findViewById<Button>(R.id.btn_destructive_cancel)
        val btnConfirm = dialog.findViewById<Button>(R.id.btn_destructive_confirm)
        assertNotNull("Cancel button should exist", btnCancel)
        assertNotNull("Log Out & Reset button should exist", btnConfirm)
        assertEquals("Cancel", btnCancel.text.toString())
        assertEquals("Log Out & Reset", btnConfirm.text.toString())
        assertTrue("Cancel button should have initial focus", btnCancel.hasFocus())

        val modalLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val modalCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val modalRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("", modalLeft?.text.toString())
        assertEquals("Select", modalCenter?.text.toString())
        assertEquals("Cancel", modalRight?.text.toString())

        // Left softkey must NOT trigger reset or dismiss
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()
        assertTrue("Recovery dialog must stay open after left softkey press", dialog.isShowing)
        assertTrue("Passcode must remain enabled after left softkey press", PasscodeManager.isEnabled(context))

        // Focus Log Out & Reset button and confirm via center key
        btnConfirm.requestFocus()
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.idleMainLooper()

        assertFalse("Recovery dialog should dismiss after confirmation", dialog.isShowing)
        assertFalse("Passcode should be disabled after reset confirmation", PasscodeManager.isEnabled(context))
        assertFalse("Passcode should be unlocked after reset", PasscodeManager.isLocked(context))
    }

    @Test
    fun testTouchKeypadButtonsAreNonFocusableAndUnlockOnValidPin() {
        PasscodeManager.setPasscode(context, "2580")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val digitIds =
            listOf(
                R.id.btn_pin_0,
                R.id.btn_pin_1,
                R.id.btn_pin_2,
                R.id.btn_pin_3,
                R.id.btn_pin_4,
                R.id.btn_pin_5,
                R.id.btn_pin_6,
                R.id.btn_pin_7,
                R.id.btn_pin_8,
                R.id.btn_pin_9,
                R.id.btn_pin_clear,
                R.id.btn_pin_biometric,
            )
        for (id in digitIds) {
            val btn = activity.findViewById<Button>(id)
            assertNotNull("Keypad button $id should exist", btn)
            assertFalse("Keypad button $id must not be focusable", btn.isFocusable)
            assertTrue("Keypad button $id must be clickable", btn.isClickable)
        }

        val tvDots = activity.findViewById<TextView>(R.id.tv_passcode_dots)
        val tvError = activity.findViewById<TextView>(R.id.tv_passcode_error)

        // Enter wrong PIN "1111" via touch
        val btn1 = activity.findViewById<Button>(R.id.btn_pin_1)
        repeat(4) { btn1.performClick() }
        assertTrue("App should remain locked after wrong touch PIN", PasscodeManager.isLocked(context))
        assertEquals("Incorrect PIN. Try again.", tvError.text.toString())
        assertEquals("0 of 4 digits entered", tvDots.contentDescription)

        // Enter "2", "9", tap Clear, then "5", "8", "0"
        activity.findViewById<Button>(R.id.btn_pin_2).performClick()
        assertEquals("1 of 4 digits entered", tvDots.contentDescription)
        activity.findViewById<Button>(R.id.btn_pin_9).performClick()
        assertEquals("2 of 4 digits entered", tvDots.contentDescription)
        activity.findViewById<Button>(R.id.btn_pin_clear).performClick()
        assertEquals("1 of 4 digits entered", tvDots.contentDescription)
        activity.findViewById<Button>(R.id.btn_pin_5).performClick()
        activity.findViewById<Button>(R.id.btn_pin_8).performClick()
        assertEquals("3 of 4 digits entered", tvDots.contentDescription)
        activity.findViewById<Button>(R.id.btn_pin_0).performClick()

        assertFalse("App should unlock after valid 4-digit touch PIN", PasscodeManager.isLocked(context))
    }

    @Test
    fun testRightSoftkeyClearsDigitsWithoutExiting() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val tvDots = activity.findViewById<TextView>(R.id.tv_passcode_dots)

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertEquals("2 of 4 digits entered", tvDots.contentDescription)

        val handled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertTrue("Right softkey should be consumed", handled)
        assertEquals("1 of 4 digits entered", tvDots.contentDescription)
        assertFalse("Right softkey must not finish activity", activity.isFinishing)
    }

    @Test
    fun testLockScreenLayoutMeasuresWithoutClippingOnSmallViewports() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        for ((widthPx, heightPx) in listOf(240 to 320, 320 to 533)) {
            val view = activity.layoutInflater.inflate(R.layout.view_passcode_lock, null)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, widthPx, heightPx)

            val tvDots = view.findViewById<View>(R.id.tv_passcode_dots)
            val keypad = view.findViewById<View>(R.id.layout_passcode_keypad)
            assertTrue("PIN dots should have positive height on ${widthPx}x$heightPx", tvDots.height > 0)
            assertTrue("Touch keypad should have positive height on ${widthPx}x$heightPx", keypad.height > 0)
        }
    }
}
