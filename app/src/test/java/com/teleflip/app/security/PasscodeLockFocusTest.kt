package com.teleflip.app.security

import android.content.Context
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.ui.PasscodeResetConfirmDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PasscodeLockFocusTest {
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
    fun testInitialFocusOnDotsAndCenterKeyDelegationDuringIncompletePin() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val tvDots = activity.findViewById<TextView>(R.id.tv_passcode_dots)
        val btnForgot = activity.findViewById<Button>(R.id.btn_passcode_forgot)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        assertNotNull("Passcode dots view should be present", tvDots)
        assertNotNull("Forgot Passcode button should be present", btnForgot)
        assertTrue("Passcode dots view should hold initial focus", tvDots.hasFocus())
        assertTrue("Forgot Passcode button should be focusable", btnForgot.isFocusable)
        assertFalse("Forgot Passcode button should not hold initial focus", btnForgot.hasFocus())
        assertEquals("Forgot", tvLeft.text.toString())
        assertEquals("", tvCenter.text.toString())
        assertEquals("Clear", tvRight.text.toString())

        // Press digit '1' (incomplete PIN)
        val digitEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)
        activity.dispatchKeyEvent(digitEvent)

        // Press D-pad Center with incomplete PIN (1 digit entered)
        val centerEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        val handled = activity.dispatchKeyEvent(centerEvent)

        assertTrue("Center key press should be handled and consumed", handled)

        // Confirm logout dialog was NOT triggered by D-pad center
        val latestDialog = ShadowDialog.getLatestDialog()
        assertTrue("No dialog should be displayed on center key press with incomplete passcode", latestDialog == null || !latestDialog.isShowing)
    }

    @Test
    fun testSoftLeftOpensForgotPasscodeDialog() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val handled = activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()

        assertTrue("KEYCODE_SOFT_LEFT should be handled", handled)
        val latestDialog = ShadowDialog.getLatestDialog() as? PasscodeResetConfirmDialog
        assertNotNull("PasscodeResetConfirmDialog should be displayed on KEYCODE_SOFT_LEFT", latestDialog)
        assertTrue("Dialog should be showing", latestDialog!!.isShowing)
    }

    @Test
    fun testDpadDownAndCenterOpensForgotPasscodeDialogAndDpadUpRestoresFocus() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val tvDots = activity.findViewById<TextView>(R.id.tv_passcode_dots)
        val btnForgot = activity.findViewById<Button>(R.id.btn_passcode_forgot)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue("D-pad down should be handled", activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue("Forgot button should hold focus after D-pad down", btnForgot.hasFocus())
        assertEquals("Log Out", tvCenter.text.toString())

        assertTrue("D-pad up should be handled", activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("Dots view should hold focus after D-pad up", tvDots.hasFocus())
        assertEquals("", tvCenter.text.toString())

        // Navigate back down and confirm with center key
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("Forgot button should hold focus", btnForgot.hasFocus())
        assertTrue("Center key should be handled", activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.idleMainLooper()

        val latestDialog = ShadowDialog.getLatestDialog() as? PasscodeResetConfirmDialog
        assertNotNull("PasscodeResetConfirmDialog should be displayed on D-pad down + center", latestDialog)
        assertTrue("Dialog should be showing", latestDialog!!.isShowing)
    }

    @Test
    fun testDigitAndDeleteReturnFocusToPasscodeDots() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val tvDots = activity.findViewById<TextView>(R.id.tv_passcode_dots)
        val btnForgot = activity.findViewById<Button>(R.id.btn_passcode_forgot)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("Forgot button should hold focus", btnForgot.hasFocus())

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        assertTrue("Digit press should return focus to dots", tvDots.hasFocus())
        assertEquals("", tvCenter.text.toString())

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("Forgot button should hold focus again", btnForgot.hasFocus())

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        assertTrue("Delete press should return focus to dots", tvDots.hasFocus())
        assertEquals("", tvCenter.text.toString())
    }

    @Test
    fun testDismissingForgotDialogRestoresFocusToDots() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val tvDots = activity.findViewById<TextView>(R.id.tv_passcode_dots)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as PasscodeResetConfirmDialog
        assertTrue("Dialog should be showing", dialog.isShowing)
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.idleMainLooper()

        assertFalse("Dialog should be dismissed", dialog.isShowing)
        assertTrue("Focus should return to dots after cancel", tvDots.hasFocus())
        assertEquals("", tvCenter.text.toString())

        // Subsequent center press should not reopen the logout dialog
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        ShadowLooper.idleMainLooper()
        val afterDialog = ShadowDialog.getLatestDialog()
        assertTrue("Center press after cancel should not reopen dialog", afterDialog == null || !afterDialog.isShowing)
    }

    @Test
    fun testConfirmingForgotDialogClearsPendingNavigationAndOpensLogin() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        activity.pendingTargetChatId = 4242L
        val pendingNavField = MainActivity::class.java.getDeclaredField("pendingNavigationAction")
        pendingNavField.isAccessible = true
        pendingNavField.set(activity, { })

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as PasscodeResetConfirmDialog
        assertTrue("Dialog should be showing", dialog.isShowing)
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()

        assertEquals(0L, activity.pendingTargetChatId)
        assertNull(pendingNavField.get(activity))
        assertFalse("Passcode should be disabled after reset", PasscodeManager.isEnabled(context))

        val currentScreenField = MainActivity::class.java.getDeclaredField("currentScreen")
        currentScreenField.isAccessible = true
        assertEquals(Screen.LOGIN, currentScreenField.get(activity))
        shadowOf(activity.mainLooper).idle()
    }

    @Test
    fun testForgotPasscodeButtonTouchClickStillTriggersDialog() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val btnForgot = activity.findViewById<Button>(R.id.btn_passcode_forgot)
        assertNotNull("Forgot Passcode button should be present", btnForgot)

        // Direct touch/click on the button should still present the dialog
        btnForgot.performClick()

        val latestDialog = ShadowDialog.getLatestDialog() as? PasscodeResetConfirmDialog
        assertNotNull("PasscodeResetConfirmDialog should be displayed when forgot button is clicked directly", latestDialog)
        assertTrue("Dialog should be showing", latestDialog!!.isShowing)
    }

    @Test
    fun testCompletePasscodeEntryUnlocksOnCenterKey() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        // Enter 4 digits "1234"
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))

        // Note: 4th digit automatically calls attemptPasscodeUnlock()
        assertFalse("App should be unlocked after correct 4-digit passcode entry", PasscodeManager.isLocked(context))
    }
}
