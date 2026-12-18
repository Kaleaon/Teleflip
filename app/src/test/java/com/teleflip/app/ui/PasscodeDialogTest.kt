package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.security.CredentialStore
import com.teleflip.app.security.PasscodeManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PasscodeDialogTest {
    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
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
    fun testPasscodeDialogHidesAndRestoresActivitySoftkeyBar() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val softkeyBar = activity.findViewById<View>(R.id.softkey_bar)
        assertEquals(View.VISIBLE, softkeyBar.visibility)

        val dialog =
            PasscodeDialog(
                context = activity,
                title = "Set 4-Digit Passcode",
                subtitle = "Enter a new 4-digit PIN",
                confirmLabel = "Next",
                onConfirmed = {},
            )
        dialog.show()
        ShadowLooper.idleMainLooper()

        assertEquals(View.GONE, softkeyBar.visibility)

        val dialogLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val dialogCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val dialogRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("Next", dialogLeft?.text.toString())
        assertEquals("Next", dialogCenter?.text.toString())
        assertEquals("Cancel", dialogRight?.text.toString())

        dialog.dismiss()
        ShadowLooper.idleMainLooper()

        assertEquals(View.VISIBLE, softkeyBar.visibility)
    }

    @Test
    fun testPasscodeDialogAcceptsHardwareDigitsAndBackspace() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        var confirmed: String? = null

        val dialog =
            PasscodeDialog(
                context = activity,
                title = "Set 4-Digit Passcode",
                subtitle = "Enter a new 4-digit PIN",
                confirmLabel = "Next",
                onConfirmed = { confirmed = it },
            )
        dialog.show()

        val tvDots = dialog.findViewById<TextView>(R.id.tv_passcode_dialog_dots)
        assertNotNull(tvDots)
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, tvDots!!.accessibilityLiveRegion)
        assertEquals("0 of 4 digits entered", tvDots.contentDescription)

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        assertEquals("1 of 4 digits entered", tvDots.contentDescription)

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7))
        assertEquals("4 of 4 digits entered", tvDots.contentDescription)

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))

        assertEquals("1357", confirmed)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testPasscodeDialogAcceptsTouchButtonsAndInlineValidationErrors() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        var confirmed: String? = null

        val dialog =
            PasscodeDialog(
                context = activity,
                title = "Confirm Passcode",
                subtitle = "Re-enter your 4-digit PIN",
                confirmLabel = "Confirm",
                validate = { pin -> if (pin == "2468") null else "Passcodes do not match" },
                onConfirmed = { confirmed = it },
            )
        dialog.show()

        val btn2 = dialog.findViewById<Button>(R.id.btn_dialog_pin_2)!!
        val btn4 = dialog.findViewById<Button>(R.id.btn_dialog_pin_4)!!
        val btn6 = dialog.findViewById<Button>(R.id.btn_dialog_pin_6)!!
        val btn8 = dialog.findViewById<Button>(R.id.btn_dialog_pin_8)!!
        val btn9 = dialog.findViewById<Button>(R.id.btn_dialog_pin_9)!!
        val btnClear = dialog.findViewById<Button>(R.id.btn_dialog_pin_clear)!!
        val tvDots = dialog.findViewById<TextView>(R.id.tv_passcode_dialog_dots)!!
        val tvError = dialog.findViewById<TextView>(R.id.tv_passcode_dialog_error)!!

        assertFalse("Touch digit buttons must not steal D-pad focus", btn2.isFocusable)
        assertFalse("Touch clear button must not steal D-pad focus", btnClear.isFocusable)
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE, tvError.accessibilityLiveRegion)

        // Attempt confirm with short PIN (< 4 digits)
        btn2.performClick()
        btn4.performClick()
        dialog.findViewById<TextView>(R.id.tv_softkey_left)!!.performClick()

        assertTrue("Dialog should remain open on short PIN error", dialog.isShowing)
        assertNull(confirmed)
        assertEquals(View.VISIBLE, tvError.visibility)
        assertEquals("Passcode must be exactly 4 digits", tvError.text.toString())
        assertEquals("0 of 4 digits entered", tvDots.contentDescription)

        // Attempt confirm with mismatched PIN
        btn9.performClick()
        btn9.performClick()
        btn9.performClick()
        btn9.performClick()
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))

        assertTrue("Dialog should remain open on mismatch error", dialog.isShowing)
        assertNull(confirmed)
        assertEquals(View.VISIBLE, tvError.visibility)
        assertEquals("Passcodes do not match", tvError.text.toString())
        assertEquals("0 of 4 digits entered", tvDots.contentDescription)

        // Retry with matching PIN via touch buttons (and Clear)
        btn2.performClick()
        btn9.performClick()
        btnClear.performClick()
        btn4.performClick()
        btn6.performClick()
        btn8.performClick()
        dialog.findViewById<TextView>(R.id.tv_softkey_center)!!.performClick()

        assertEquals("2468", confirmed)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testSettingsPasscodeMenuOpensPasscodeDialogForEnableFlow() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val getter = MainActivity::class.java.getDeclaredMethod("getPasscodeLockDialogs")
        getter.isAccessible = true
        val dialogs = getter.invoke(activity) as PasscodeLockDialogs

        var changed = false
        dialogs.showPasscodeSettingsDialog { changed = true }
        ShadowLooper.idleMainLooper()

        val menuDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("OptionsMenuDialog should be shown", menuDialog)
        // Press '1' to select "Enable 4-Digit Passcode"
        menuDialog!!.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()

        val newPinDialog = ShadowDialog.getLatestDialog() as? PasscodeDialog
        assertNotNull("PasscodeDialog should open for new PIN", newPinDialog)
        assertTrue(newPinDialog!!.isShowing)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.softkey_bar).visibility)

        // Enter "4321" and confirm with LSK
        for (key in listOf(KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_1)) {
            newPinDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        }
        newPinDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()

        val confirmDialog = ShadowDialog.getLatestDialog() as? PasscodeDialog
        assertNotNull("Confirm PasscodeDialog should open", confirmDialog)
        assertTrue(confirmDialog!!.isShowing)

        // Confirm "4321"
        for (key in listOf(KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_1)) {
            confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        }
        confirmDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()

        assertTrue("onChanged should be invoked after enabling passcode", changed)
        assertTrue("Passcode should be enabled", PasscodeManager.isEnabled(activity))
        assertTrue("Saved passcode should verify", PasscodeManager.verifyPasscode(activity, "4321"))
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.softkey_bar).visibility)
    }

    @Test
    fun testPasscodeDialogLayoutsMeasureWithoutClippingOnSmallViewports() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        for ((widthPx, heightPx) in listOf(240 to 320, 320 to 533)) {
            val view = activity.layoutInflater.inflate(R.layout.dialog_passcode, null)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, widthPx, heightPx)

            val softkeyBar = view.findViewById<View>(R.id.softkey_bar)
            val tvDots = view.findViewById<View>(R.id.tv_passcode_dialog_dots)
            assertTrue("Softkey bar should stay within ${widthPx}x$heightPx", softkeyBar.bottom <= heightPx && softkeyBar.height > 0)
            assertTrue("PIN dots should have positive height on ${widthPx}x$heightPx", tvDots.height > 0)
        }
    }

    @Test
    fun testRightSoftkeySwitchesToClearAndDeletesSingleDigit() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val dialog =
            PasscodeDialog(
                context = activity,
                title = "Set 4-Digit Passcode",
                subtitle = "Enter a new 4-digit PIN",
                confirmLabel = "Next",
                onConfirmed = {},
            )
        dialog.show()

        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)!!
        val tvDots = dialog.findViewById<TextView>(R.id.tv_passcode_dialog_dots)!!
        assertEquals("Cancel", tvRight.text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        assertEquals("Clear", tvRight.text.toString())
        assertEquals("1 of 4 digits entered", tvDots.contentDescription)

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertEquals("Clear", tvRight.text.toString())
        assertEquals("2 of 4 digits entered", tvDots.contentDescription)

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertTrue("Dialog should remain open after deleting one digit", dialog.isShowing)
        assertEquals("1 of 4 digits entered", tvDots.contentDescription)
        assertEquals("Clear", tvRight.text.toString())
    }

    @Test
    fun testVendorRightSoftkeysDeleteDigitsRestoreCancelAndDismissOnSecondPress() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        for (vendorKeyCode in SoftkeyUtils.VENDOR_SOFT_RIGHT_KEYCODES) {
            val dialog =
                PasscodeDialog(
                    context = activity,
                    title = "Set 4-Digit Passcode",
                    subtitle = "Enter a new 4-digit PIN",
                    confirmLabel = "Next",
                    onConfirmed = {},
                )
            dialog.show()

            val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)!!
            val tvDots = dialog.findViewById<TextView>(R.id.tv_passcode_dialog_dots)!!

            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
            assertEquals("Clear", tvRight.text.toString())
            assertEquals("1 of 4 digits entered", tvDots.contentDescription)

            // First press deletes the last digit and restores Cancel
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, vendorKeyCode))
            assertTrue("Dialog should remain open after clearing last digit for keyCode=$vendorKeyCode", dialog.isShowing)
            assertEquals("0 of 4 digits entered", tvDots.contentDescription)
            assertEquals("Cancel", tvRight.text.toString())

            // Second press dismisses the dialog
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, vendorKeyCode))
            assertFalse("Dialog should dismiss on Cancel press for keyCode=$vendorKeyCode", dialog.isShowing)
        }
    }

    @Test
    fun testValidationErrorResetsRightSoftkeyToCancelAndBackStillDismissesWithDigits() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val dialog =
            PasscodeDialog(
                context = activity,
                title = "Confirm Passcode",
                subtitle = "Re-enter your 4-digit PIN",
                confirmLabel = "Confirm",
                validate = { pin -> if (pin == "2468") null else "Passcodes do not match" },
                onConfirmed = {},
            )
        dialog.show()

        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)!!
        val tvDots = dialog.findViewById<TextView>(R.id.tv_passcode_dialog_dots)!!

        // Short PIN error resets entry and restores Cancel
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        assertEquals("Clear", tvRight.text.toString())
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertTrue(dialog.isShowing)
        assertEquals("0 of 4 digits entered", tvDots.contentDescription)
        assertEquals("Cancel", tvRight.text.toString())

        // Mismatch validation error resets entry and restores Cancel
        for (key in listOf(KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_9)) {
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        }
        assertEquals("Clear", tvRight.text.toString())
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(dialog.isShowing)
        assertEquals("0 of 4 digits entered", tvDots.contentDescription)
        assertEquals("Cancel", tvRight.text.toString())

        // KEYCODE_BACK still dismisses even when digits are entered
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertEquals("Clear", tvRight.text.toString())
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        assertFalse("KEYCODE_BACK should dismiss dialog even with digits entered", dialog.isShowing)
    }

    @Test
    fun testValidateAsyncRunsOffMainThreadIgnoresDuplicateTapsAndCancelsOnDismiss() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val mainThreadName = Thread.currentThread().name
        val validationThreadName = java.util.concurrent.atomic.AtomicReference(mainThreadName)
        val invocations = AtomicInteger(0)
        val startedLatch = CountDownLatch(1)
        val cancelled = AtomicBoolean(false)
        val firstGate = CompletableDeferred<String?>()
        var confirmedPin: String? = null

        val dialog =
            PasscodeDialog(
                context = activity,
                title = "Enter Current Passcode",
                subtitle = "Enter your current 4-digit PIN",
                confirmLabel = "Verify",
                validateAsync = {
                    validationThreadName.set(Thread.currentThread().name)
                    invocations.incrementAndGet()
                    startedLatch.countDown()
                    try {
                        firstGate.await()
                    } catch (expectedCancel: kotlinx.coroutines.CancellationException) {
                        cancelled.set(true)
                        throw expectedCancel
                    }
                },
                validationDispatcher = Dispatchers.Default,
                onConfirmed = { confirmedPin = it },
            )
        dialog.show()

        for (key in listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4)) {
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        }
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertTrue("Async validation should start", startedLatch.await(2, TimeUnit.SECONDS))
        assertNotEquals("validateAsync must run off the main thread", mainThreadName, validationThreadName.get())

        // Duplicate confirm taps, extra digits, and backspace are ignored while busy.
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_9))
        assertEquals(1, invocations.get())
        assertEquals("4 of 4 digits entered", dialog.findViewById<TextView>(R.id.tv_passcode_dialog_dots)!!.contentDescription)

        // Dismiss cancels pending verification cleanly without invoking onConfirmed.
        dialog.dismiss()
        waitUntil { cancelled.get() }
        assertTrue("Pending validateAsync should be cancelled on dismiss", cancelled.get())
        assertNull(confirmedPin)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testValidateAsyncCompletesErrorAndSuccessPathsOffMainThread() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val mainThreadName = Thread.currentThread().name
        val validationThreadName = java.util.concurrent.atomic.AtomicReference(mainThreadName)
        var confirmedPin: String? = null

        val dialog =
            PasscodeDialog(
                context = activity,
                title = "Enter Current Passcode",
                subtitle = "Enter your current 4-digit PIN",
                confirmLabel = "Verify",
                validateAsync = { pin ->
                    validationThreadName.set(Thread.currentThread().name)
                    if (pin == "2468") null else "Incorrect passcode"
                },
                validationDispatcher = Dispatchers.Default,
                onConfirmed = { confirmedPin = it },
            )
        dialog.show()

        for (key in listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_1)) {
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        }
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        waitUntil {
            ShadowLooper.idleMainLooper()
            dialog.findViewById<TextView>(R.id.tv_passcode_dialog_error)?.text.toString() == "Incorrect passcode"
        }
        assertTrue(dialog.isShowing)
        assertNull(confirmedPin)
        assertNotEquals(mainThreadName, validationThreadName.get())

        for (key in listOf(KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_8)) {
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        }
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        waitUntil {
            ShadowLooper.idleMainLooper()
            confirmedPin == "2468"
        }
        assertEquals("2468", confirmedPin)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testPasscodeLockDialogsIgnoresInputWhileAsyncUnlockIsInFlight() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        PasscodeManager.setPasscode(context, "1234")
        PasscodeManager.lock()

        val releaseGate = CountDownLatch(1)
        val startedGate = CountDownLatch(1)
        val dispatchCount = AtomicInteger(0)
        PasscodeManager.defaultDispatcher =
            object : kotlinx.coroutines.CoroutineDispatcher() {
                override fun dispatch(
                    context: kotlin.coroutines.CoroutineContext,
                    block: kotlinx.coroutines.Runnable,
                ) {
                    Dispatchers.Default.dispatch(context) {
                        dispatchCount.incrementAndGet()
                        startedGate.countDown()
                        releaseGate.await(2, TimeUnit.SECONDS)
                        block.run()
                    }
                }
            }
        PasscodeManager.ioDispatcher = Dispatchers.IO

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val launchStartNs = System.nanoTime()
        for (key in listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4)) {
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        }
        val mainThreadDispatchMs = (System.nanoTime() - launchStartNs) / 1_000_000.0
        waitUntil {
            ShadowLooper.idleMainLooper()
            startedGate.count == 0L
        }
        assertEquals("Async unlock should start on background thread", 0L, startedGate.count)

        // While unlock is in flight, extra digits, backspace, and center confirmations are ignored.
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_9))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(1, dispatchCount.get())
        assertEquals("1234", activity.passcodeEntry)

        releaseGate.countDown()
        waitUntil {
            ShadowLooper.idleMainLooper()
            !PasscodeManager.isLocked(context)
        }
        assertFalse("App should unlock after async verification completes", PasscodeManager.isLocked(context))
        println("BENCHMARK: Lock-screen async unlock main-thread dispatch=%.3fms".format(mainThreadDispatchMs))
    }

    @Test
    fun testPasscodeDialogIgnoresRepeatedDigitsAndDeletesAndConsumesActionUp() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        var confirmed: String? = null

        val dialog =
            PasscodeDialog(
                context = activity,
                title = "Set 4-Digit Passcode",
                subtitle = "Enter a new 4-digit PIN",
                confirmLabel = "Next",
                onConfirmed = { confirmed = it },
            )
        dialog.show()

        val tvDots = dialog.findViewById<TextView>(R.id.tv_passcode_dialog_dots)!!
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1, 0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1, 1)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1, 2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_1, 0)))
        assertEquals("1 of 4 digits entered", tvDots.contentDescription)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL, 0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL, 1)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL, 0)))
        assertEquals("1 of 4 digits entered", tvDots.contentDescription)

        for (key in listOf(KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_7)) {
            assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, key, 0)))
            assertTrue(dialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, key, 0)))
        }
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals("1357", confirmed)
        assertFalse(dialog.isShowing)
    }

    private fun waitUntil(
        timeoutMs: Long = 2_000L,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
    }
}
