package com.teleflip.app.security

import android.content.Context
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.ui.DestructiveActionDialog
import com.teleflip.app.ui.PasscodeLockDialogs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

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
        val expectedIdleCenter = if (PasscodeManager.canAuthenticate(activity)) "Bio" else ""
        assertEquals(expectedIdleCenter, tvCenter.text.toString())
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
        val latestDialog = ShadowDialog.getLatestDialog() as? DestructiveActionDialog
        assertNotNull("DestructiveActionDialog should be displayed on KEYCODE_SOFT_LEFT", latestDialog)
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
        val expectedIdleCenter = if (PasscodeManager.canAuthenticate(activity)) "Bio" else ""
        assertEquals(expectedIdleCenter, tvCenter.text.toString())

        // Navigate back down and confirm with center key
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue("Forgot button should hold focus", btnForgot.hasFocus())
        assertTrue("Center key should be handled", activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.idleMainLooper()

        val latestDialog = ShadowDialog.getLatestDialog() as? DestructiveActionDialog
        assertNotNull("DestructiveActionDialog should be displayed on D-pad down + center", latestDialog)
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
        val expectedIdleCenter = if (PasscodeManager.canAuthenticate(activity)) "Bio" else ""
        assertEquals(expectedIdleCenter, tvCenter.text.toString())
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

        val dialog = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        assertTrue("Dialog should be showing", dialog.isShowing)
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.idleMainLooper()

        assertFalse("Dialog should be dismissed", dialog.isShowing)
        assertTrue("Focus should return to dots after cancel", tvDots.hasFocus())
        val expectedIdleCenter = if (PasscodeManager.canAuthenticate(activity)) "Bio" else ""
        assertEquals(expectedIdleCenter, tvCenter.text.toString())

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

        val dialog = ShadowDialog.getLatestDialog() as DestructiveActionDialog
        assertTrue("Dialog should be showing", dialog.isShowing)
        // Left softkey must be a no-op on destructive confirmation
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()
        assertTrue("Dialog must remain showing after left softkey press", dialog.isShowing)

        // Focus Log Out & Reset button and confirm via center key
        val btnConfirm = dialog.findViewById<Button>(R.id.btn_destructive_confirm)
        assertNotNull("Confirm button should be present", btnConfirm)
        btnConfirm.requestFocus()
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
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

        val latestDialog = ShadowDialog.getLatestDialog() as? DestructiveActionDialog
        assertNotNull("DestructiveActionDialog should be displayed when forgot button is clicked directly", latestDialog)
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

    @Test
    fun testBiometricRetryViaCenterSoftkeyAndStarShortcut() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val dialogs = getPasscodeLockDialogs(activity)
        val biometricPrompts = AtomicInteger(0)
        dialogs.canAuthenticateBiometric = { true }
        dialogs.promptBiometricUnlock = { _, _, _ -> biometricPrompts.incrementAndGet() }
        dialogs.renderPasscodeUnlockScreen()

        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        assertEquals("Initial biometric prompt should fire once", 1, biometricPrompts.get())
        assertEquals("Bio", tvCenter.text.toString())

        // Center softkey triggers biometric retry only on initial ACTION_DOWN
        assertTrue(activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1)))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0)))
        assertEquals("Center key should retry biometric once", 2, biometricPrompts.get())

        // Star key triggers biometric retry only on initial ACTION_DOWN
        assertTrue(activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 0)))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 1)))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR, 0)))
        assertEquals("Star key should retry biometric once", 3, biometricPrompts.get())

        // Entering a digit hides "Bio" and prevents center from launching biometrics
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        assertEquals("", tvCenter.text.toString())
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertEquals("Center key with partial PIN must not launch biometric", 3, biometricPrompts.get())

        // Focusing forgot button shows "Log Out", deleting the digit restores "Bio"
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals("Log Out", tvCenter.text.toString())
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        assertEquals("Bio", tvCenter.text.toString())
    }

    @Test
    fun testBiometricUnavailableKeepsCenterEmptyAndStarSilent() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val dialogs = getPasscodeLockDialogs(activity)
        val biometricPrompts = AtomicInteger(0)
        dialogs.canAuthenticateBiometric = { false }
        dialogs.promptBiometricUnlock = { _, _, _ -> biometricPrompts.incrementAndGet() }
        dialogs.renderPasscodeUnlockScreen()

        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvError = activity.findViewById<TextView>(R.id.tv_passcode_error)
        assertEquals("", tvCenter.text.toString())

        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR)))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertEquals(0, biometricPrompts.get())
        assertEquals("", tvError.text.toString())
    }

    @Test
    fun testBiometricRetryIgnoredWhileUnlockIsInFlight() {
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val startedGate = CountDownLatch(1)
        val releaseGate = CountDownLatch(1)
        PasscodeManager.defaultDispatcher =
            object : CoroutineDispatcher() {
                override fun dispatch(
                    context: CoroutineContext,
                    block: Runnable,
                ) {
                    Dispatchers.Default.dispatch(context) {
                        startedGate.countDown()
                        releaseGate.await(2, TimeUnit.SECONDS)
                        block.run()
                    }
                }
            }
        PasscodeManager.ioDispatcher = Dispatchers.IO

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val dialogs = getPasscodeLockDialogs(activity)
        val biometricPrompts = AtomicInteger(0)
        dialogs.canAuthenticateBiometric = { true }
        dialogs.promptBiometricUnlock = { _, _, _ -> biometricPrompts.incrementAndGet() }
        dialogs.renderPasscodeUnlockScreen()
        assertEquals(1, biometricPrompts.get())

        for (key in listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4)) {
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        }
        val startDeadline = System.currentTimeMillis() + 2_000L
        while (startedGate.count > 0L && System.currentTimeMillis() < startDeadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
        }
        assertEquals("Async unlock should start", 0L, startedGate.count)

        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        assertEquals("Unlock", tvCenter.text.toString())
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        dialogs.triggerBiometricUnlock()
        assertEquals("Biometric prompt must not fire while unlock is in flight", 1, biometricPrompts.get())

        releaseGate.countDown()
        val deadline = System.currentTimeMillis() + 2_000L
        while (PasscodeManager.isLocked(context) && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Thread.sleep(10)
        }
        assertFalse("App should unlock after releasing gate", PasscodeManager.isLocked(context))
    }

    private fun getPasscodeLockDialogs(activity: MainActivity): PasscodeLockDialogs {
        val getter = MainActivity::class.java.getDeclaredMethod("getPasscodeLockDialogs")
        getter.isAccessible = true
        return getter.invoke(activity) as PasscodeLockDialogs
    }
}
