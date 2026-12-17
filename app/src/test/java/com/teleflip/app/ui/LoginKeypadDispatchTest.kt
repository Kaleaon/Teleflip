package com.teleflip.app.ui

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LoginKeypadDispatchTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
    }

    private fun setAuthState(
        activity: MainActivity,
        state: AuthState,
    ) {
        activity.telegramManager.setConnectionStateForTesting("Ready")
        activity.telegramManager.setAuthQueryInProgressForTesting(false)
        activity.telegramManager.setAuthStateForTesting(state)
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun testKeypadDispatchInPhoneModeRoutesFocusToInput() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitPhoneNumber(null))

        val inputContainer = activity.findViewById<LabeledInputView>(R.id.liv_login_input)
        val etLoginInput = inputContainer.editText
        assertNotNull(etLoginInput)
        assertEquals("Input container should be VISIBLE in Phone mode", View.VISIBLE, inputContainer.visibility)
        assertTrue("etLoginInput should be shown in Phone Login mode", etLoginInput.isShown)

        etLoginInput.requestFocus()
        assertTrue("etLoginInput should have focus in Phone Login mode", etLoginInput.hasFocus())

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)
        activity.dispatchKeyEvent(event)

        assertTrue("etLoginInput should retain focus when keypad key is pressed in Phone Login mode", etLoginInput.hasFocus())
    }

    @Test
    fun testKeypadDispatchInQrModeRetainsFocusOnActionButton() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitOtherDeviceConfirmation("tg://login?token=123"))

        val inputContainer = activity.findViewById<LabeledInputView>(R.id.liv_login_input)
        val etLoginInput = inputContainer.editText
        val btnPhoneLogin = activity.findViewById<Button>(R.id.btn_phone_login)

        assertNotNull(etLoginInput)
        assertNotNull(btnPhoneLogin)
        assertEquals("Input container should be GONE in QR mode", View.GONE, inputContainer.visibility)
        assertFalse("etLoginInput should not be shown in QR mode", etLoginInput.isShown)

        assertTrue("btnPhoneLogin should have focus in QR mode", btnPhoneLogin.hasFocus())

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)
        activity.dispatchKeyEvent(event)

        assertFalse("etLoginInput should not gain focus when keypad key is pressed in QR mode", etLoginInput.hasFocus())
        assertTrue("Focus should remain on btnPhoneLogin in QR mode", btnPhoneLogin.hasFocus())
    }

    @Test
    fun testTransitionFromQrToPhoneModeRestoresKeypadRouting() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        // Enter QR mode
        setAuthState(activity, AuthState.WaitOtherDeviceConfirmation("tg://login?token=123"))
        var inputContainer = activity.findViewById<LabeledInputView>(R.id.liv_login_input)
        var etLoginInput = inputContainer.editText
        assertEquals("Input container should be GONE in QR mode", View.GONE, inputContainer.visibility)
        assertFalse("etLoginInput should not be shown in QR mode", etLoginInput.isShown)

        // Switch back to Phone mode
        setAuthState(activity, AuthState.WaitPhoneNumber(null))
        inputContainer = activity.findViewById(R.id.liv_login_input)
        etLoginInput = inputContainer.editText

        assertEquals("Input container should be VISIBLE after returning to Phone mode", View.VISIBLE, inputContainer.visibility)
        assertTrue("etLoginInput should be shown after returning to Phone mode", etLoginInput.isShown)

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)
        activity.dispatchKeyEvent(event)

        assertTrue("etLoginInput should regain focus on keypad press after returning to Phone mode", etLoginInput.hasFocus())
    }

    @Test
    fun testCountryButtonVisibleAndFocusLinkedOnlyInWaitPhoneNumber() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitPhoneNumber(null))
        val btnCountry = activity.findViewById<Button>(R.id.btn_login_country)
        val inputContainer = activity.findViewById<LabeledInputView>(R.id.liv_login_input)
        val etLoginInput = inputContainer.editText
        val tvCenter = activity.findViewById<android.widget.TextView>(R.id.tv_softkey_center)

        assertNotNull(btnCountry)
        assertEquals(View.VISIBLE, btnCountry.visibility)
        assertEquals(btnCountry.id, btnCountry.nextFocusUpId)
        assertEquals(etLoginInput.id, btnCountry.nextFocusDownId)
        assertEquals(R.id.btn_login_country, etLoginInput.nextFocusUpId)
        assertTrue("Phone input should prefill calling code starting with +", etLoginInput.text.toString().startsWith("+"))

        btnCountry.requestFocus()
        assertEquals("Country", tvCenter.text.toString())

        // Manual prefix edit updates btn_login_country
        etLoginInput.setText("+44 7911 123456")
        assertTrue(
            "Country button should sync to United Kingdom (+44)",
            btnCountry.text.toString().contains("+44"),
        )

        // Hidden in WaitCode and key 0 stays strictly numeric
        setAuthState(activity, AuthState.WaitCode())
        val btnCountryInCode = activity.findViewById<Button>(R.id.btn_login_country)
        val etCodeInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        assertEquals(View.GONE, btnCountryInCode.visibility)
        assertEquals(View.NO_ID, btnCountryInCode.nextFocusUpId)
        assertEquals(View.NO_ID, btnCountryInCode.nextFocusDownId)
        assertEquals(etCodeInput.id, etCodeInput.nextFocusUpId)

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0))
        assertEquals("00", etCodeInput.text.toString())

        // Hidden in WaitPasswordRecoveryCode and WaitOtherDeviceConfirmation
        setAuthState(activity, AuthState.WaitPasswordRecoveryCode("a***@b.com", null))
        assertEquals(View.GONE, activity.findViewById<Button>(R.id.btn_login_country).visibility)

        setAuthState(activity, AuthState.WaitOtherDeviceConfirmation("tg://login?token=123"))
        assertEquals(View.GONE, activity.findViewById<Button>(R.id.btn_login_country).visibility)
    }

    @Test
    fun testZeroKeyCyclesPlusInWaitPhoneNumber() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitPhoneNumber(null))
        val etLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        etLoginInput.setText("")
        etLoginInput.requestFocus()

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0))
        assertEquals("0", etLoginInput.text.toString())
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0))
        assertEquals("+", etLoginInput.text.toString())
    }

    @Test
    fun testWaitCodeShowsDeliveryMethodCountdownAndFocusChain() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        var fakeNowMs = 100_000L
        activity.loginClockMs = { fakeNowMs }

        setAuthState(
            activity,
            AuthState.WaitCode(
                phoneNumber = "+15551234567",
                deliveryMethod = "Telegram",
                nextDeliveryMethod = "SMS",
                timeoutSeconds = 2,
                resendAvailableAtMs = fakeNowMs + 2_000L,
            ),
        )

        val tvStatus = activity.findViewById<TextView>(R.id.tv_login_status)
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
        val btnResend = activity.findViewById<Button>(R.id.btn_resend_code)
        val btnEditPhone = activity.findViewById<Button>(R.id.btn_edit_phone)

        assertTrue("Status should show Telegram delivery method", tvStatus.text.toString().contains("Telegram"))
        assertTrue("Status should show phone number", tvStatus.text.toString().contains("+15551234567"))
        assertEquals(View.VISIBLE, btnResend.visibility)
        assertEquals(View.VISIBLE, btnEditPhone.visibility)
        assertFalse("Resend button should be disabled while countdown is active", btnResend.isEnabled)
        assertTrue("Resend button should show countdown seconds", btnResend.text.toString().contains("2s"))

        // Verify D-pad focus chain includes resend and edit phone buttons
        assertEquals(R.id.btn_resend_code, btnSubmit.nextFocusDownId)
        assertEquals(R.id.btn_login_submit, btnResend.nextFocusUpId)
        assertEquals(R.id.btn_edit_phone, btnResend.nextFocusDownId)
        assertEquals(R.id.btn_resend_code, btnEditPhone.nextFocusUpId)

        // Advance clock past deadline and idle looper to expire countdown
        fakeNowMs += 2_000L
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)

        assertTrue("Resend button should become enabled after countdown expires", btnResend.isEnabled)
        assertEquals("Resend via SMS", btnResend.text.toString())
    }

    @Test
    fun testWaitCodeStatusSurvivesLateConnectionAndFailoverUpdates() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(
            activity,
            AuthState.WaitCode(
                phoneNumber = "+15551234567",
                deliveryMethod = "Telegram",
                nextDeliveryMethod = "SMS",
            ),
        )
        val tvStatus = activity.findViewById<TextView>(R.id.tv_login_status)
        assertTrue(tvStatus.text.toString().contains("Telegram"))

        // Late async collectors must not erase the delivery info
        // (CI #928/#935 flake); the retry button still appears.
        activity.telegramManager.setConnectionStateForTesting("Init error")
        ShadowLooper.idleMainLooper()
        assertTrue(tvStatus.text.toString().contains("Telegram"))
        assertEquals(View.VISIBLE, activity.findViewById<Button>(R.id.btn_retry_connection).visibility)

        activity.telegramManager.setFailoverStatus("🔴 Proxy failover: All stored proxies unreachable")
        ShadowLooper.idleMainLooper()
        assertTrue(tvStatus.text.toString().contains("Telegram"))
    }

    @Test
    fun testWaitCodeHidesResendWhenNextDeliveryMethodIsNull() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(
            activity,
            AuthState.WaitCode(
                phoneNumber = "+15551234567",
                deliveryMethod = "SMS",
                nextDeliveryMethod = null,
            ),
        )

        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
        val btnResend = activity.findViewById<Button>(R.id.btn_resend_code)
        val btnEditPhone = activity.findViewById<Button>(R.id.btn_edit_phone)

        assertEquals("Resend button should be GONE when nextDeliveryMethod is null", View.GONE, btnResend.visibility)
        assertEquals(View.VISIBLE, btnEditPhone.visibility)
        assertEquals(R.id.btn_edit_phone, btnSubmit.nextFocusDownId)
        assertEquals(R.id.btn_login_submit, btnEditPhone.nextFocusUpId)
    }

    @Test
    fun testWaitCodeAlphanumericEnablesLetterInput() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(
            activity,
            AuthState.WaitCode(
                phoneNumber = "+15551234567",
                deliveryMethod = "SMS",
                isAlphanumeric = true,
            ),
        )

        val inputContainer = activity.findViewById<LabeledInputView>(R.id.liv_login_input)
        val etLoginInput = inputContainer.editText
        assertEquals(View.VISIBLE, inputContainer.modeView.visibility)
        assertTrue(
            "Alphanumeric code should use text inputType",
            (etLoginInput.inputType and InputType.TYPE_CLASS_TEXT) == InputType.TYPE_CLASS_TEXT,
        )

        // Pressing key 2 in LOWER mode should type 'a' instead of '2'
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertEquals("a", etLoginInput.text.toString())
    }

    @Test
    fun testWaitCodeBackAndRightSoftkeyReturnToPhoneEditAndBlockWhileInFlight() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        val waitCodeState =
            AuthState.WaitCode(
                phoneNumber = "+15551234567",
                deliveryMethod = "Telegram",
                nextDeliveryMethod = "SMS",
            )
        setAuthState(activity, waitCodeState)

        val tvRsk = activity.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("Back", tvRsk.text.toString())

        // While an auth query is in progress, Back and RSK must be blocked
        activity.telegramManager.setAuthQueryInProgressForTesting(true)
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertTrue("Back should be blocked while auth query is in flight", activity.telegramManager.authState.value is AuthState.WaitCode)
        assertFalse("Activity should not finish on WaitCode Back", activity.isFinishing)

        tvRsk.performClick()
        ShadowLooper.idleMainLooper()
        assertTrue("RSK should be blocked while auth query is in flight", activity.telegramManager.authState.value is AuthState.WaitCode)

        // Once idle, Back returns to WaitPhoneNumber with phone preserved
        activity.telegramManager.setAuthQueryInProgressForTesting(false)
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        val waitPhone = activity.telegramManager.authState.value as? AuthState.WaitPhoneNumber
        assertNotNull("Back from WaitCode should return to WaitPhoneNumber", waitPhone)
        assertEquals("+15551234567", waitPhone!!.initialPhoneNumber)
        assertFalse("Activity should not finish when returning to phone edit", activity.isFinishing)

        val etLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        assertEquals("+15551234567", etLoginInput.text.toString())

        // Re-enter WaitCode and verify RSK also returns to WaitPhoneNumber
        setAuthState(activity, waitCodeState)
        tvRsk.performClick()
        ShadowLooper.idleMainLooper()
        assertTrue("RSK from WaitCode should return to WaitPhoneNumber", activity.telegramManager.authState.value is AuthState.WaitPhoneNumber)
        assertFalse("Activity should not finish on WaitCode RSK", activity.isFinishing)
    }

    @Test
    fun testWaitCodeCenterKeyClicksFocusedEditPhoneButton() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(
            activity,
            AuthState.WaitCode(
                phoneNumber = "+15551234567",
                deliveryMethod = "Telegram",
                nextDeliveryMethod = "SMS",
            ),
        )

        val btnEditPhone = activity.findViewById<Button>(R.id.btn_edit_phone)
        btnEditPhone.isFocusableInTouchMode = true
        assertTrue("btn_edit_phone should take focus", btnEditPhone.requestFocus())
        assertTrue("btn_edit_phone should have focus", btnEditPhone.hasFocus())
        assertTrue("btn_edit_phone should be enabled", btnEditPhone.isEnabled)

        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        assertEquals("Edit Phone", tvCenter.text.toString())
        tvCenter.performClick()
        ShadowLooper.idleMainLooper()

        assertTrue(
            "Center softkey on focused btn_edit_phone should navigate to WaitPhoneNumber (was ${activity.telegramManager.authState.value})",
            activity.telegramManager.authState.value is AuthState.WaitPhoneNumber,
        )
    }

    @Test
    fun testWaitPhoneNumberBackStillFinishesActivity() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitPhoneNumber(null))

        val tvRsk = activity.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("Exit", tvRsk.text.toString())

        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertTrue("Back on WaitPhoneNumber should still finish activity", activity.isFinishing)
    }

    @Test
    fun testQrModeBidirectionalFocusChainSkipsHiddenInput() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        activity.telegramManager.setConnectionStateForTesting("Offline")
        setAuthState(activity, AuthState.WaitOtherDeviceConfirmation("tg://login?token=123"))

        val etLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        val btnPhoneLogin = activity.findViewById<Button>(R.id.btn_phone_login)
        val btnRetry = activity.findViewById<Button>(R.id.btn_retry_connection)
        val btnProxy = activity.findViewById<Button>(R.id.btn_login_proxy)
        val btnConfig = activity.findViewById<Button>(R.id.btn_config_credentials)

        assertEquals(View.NO_ID, etLoginInput.nextFocusUpId)
        assertEquals(View.NO_ID, etLoginInput.nextFocusDownId)
        assertEquals(btnPhoneLogin.id, btnPhoneLogin.nextFocusUpId)
        assertEquals(btnProxy.id, btnPhoneLogin.nextFocusDownId)
        assertEquals(btnPhoneLogin.id, btnProxy.nextFocusUpId)
        assertEquals(btnConfig.id, btnProxy.nextFocusDownId)
        assertEquals(btnProxy.id, btnConfig.nextFocusUpId)
        assertEquals(btnConfig.id, btnConfig.nextFocusDownId)

        activity.telegramManager.setConnectionStateForTesting("Init error")
        ShadowLooper.idleMainLooper()

        assertEquals(View.VISIBLE, btnRetry.visibility)
        assertEquals(btnRetry.id, btnPhoneLogin.nextFocusDownId)
        assertEquals(btnPhoneLogin.id, btnRetry.nextFocusUpId)
        assertEquals(btnProxy.id, btnRetry.nextFocusDownId)
        assertEquals(btnRetry.id, btnProxy.nextFocusUpId)
    }

    @Test
    fun testFocusChangeFromPasswordInputCommitsPendingCharAndUpdatesSoftkey() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitPassword(hint = "secret"))

        val etLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        val btnForgot = activity.findViewById<Button>(R.id.btn_forgot_password)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(etLoginInput.hasFocus())
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertEquals("a", etLoginInput.text.toString())

        // Moving focus to a login button must update softkey AND keep KeypadInputEngine's commitCurrentChar listener intact
        btnForgot.requestFocus()
        assertTrue(btnForgot.hasFocus())
        assertEquals("Forgot", tvCenter.text.toString())

        // Pressing key 2 again should start a new character ('a' -> "aa"), proving the prior 'a' was committed on focus loss
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertTrue(etLoginInput.hasFocus())
        assertEquals("aa", etLoginInput.text.toString())
        assertEquals("Submit", tvCenter.text.toString())
    }

    @Test
    fun testWaitPasswordRecoveryCodeShowsResendResetAndRestoresProgressState() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitPasswordRecoveryCode("a***@example.com"))

        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
        val btnResend = activity.findViewById<Button>(R.id.btn_resend_code)
        val btnReset = activity.findViewById<Button>(R.id.btn_reset_account)

        assertEquals("Submit Recovery Code", btnSubmit.text.toString())
        assertEquals(View.VISIBLE, btnResend.visibility)
        assertEquals("Resend Recovery Code", btnResend.text.toString())
        assertTrue("Resend Recovery Code button should be enabled", btnResend.isEnabled)
        assertEquals(View.VISIBLE, btnReset.visibility)

        // A late async "Init error" surfaces the retry button between
        // resend and reset in the focus chain (CI #1378); re-assert the
        // ready connection this test set up so the chain is the one
        // under test, then assert before the looper can deliver another.
        activity.telegramManager.setConnectionStateForTesting("Ready")
        ShadowLooper.idleMainLooper()

        assertEquals(R.id.btn_resend_code, btnSubmit.nextFocusDownId)
        assertEquals(R.id.btn_login_submit, btnResend.nextFocusUpId)
        assertEquals(R.id.btn_reset_account, btnResend.nextFocusDownId)
        assertEquals(R.id.btn_resend_code, btnReset.nextFocusUpId)

        // Progress cycle should disable then re-enable resend and keep Submit Recovery Code text
        activity.telegramManager.setAuthQueryInProgressForTesting(true)
        ShadowLooper.idleMainLooper()
        assertFalse(btnSubmit.isEnabled)
        assertEquals("Sending...", btnSubmit.text.toString())
        assertFalse(btnResend.isEnabled)

        activity.telegramManager.setAuthQueryInProgressForTesting(false)
        ShadowLooper.idleMainLooper()
        assertTrue(btnSubmit.isEnabled)
        assertEquals("Submit Recovery Code", btnSubmit.text.toString())
        assertTrue("Resend Recovery Code button should re-enable after request completes", btnResend.isEnabled)
    }

    @Test
    fun testWaitPasswordRecoveryCodeBackAndRightSoftkeyReturnToPasswordAndBlockWhileInFlight() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        val recoveryState = AuthState.WaitPasswordRecoveryCode("a***@example.com")
        setAuthState(activity, recoveryState)

        val tvRsk = activity.findViewById<TextView>(R.id.tv_softkey_right)
        assertEquals("Back", tvRsk.text.toString())

        // While an auth query is in progress, hardware Back and RSK must be suppressed
        activity.telegramManager.setAuthQueryInProgressForTesting(true)
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertTrue(
            "Back should be blocked while auth query is in flight",
            activity.telegramManager.authState.value is AuthState.WaitPasswordRecoveryCode,
        )
        assertFalse("Activity should not finish on WaitPasswordRecoveryCode Back", activity.isFinishing)

        tvRsk.performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(
            "RSK should be blocked while auth query is in flight",
            activity.telegramManager.authState.value is AuthState.WaitPasswordRecoveryCode,
        )

        // Once idle, hardware Back returns to WaitPassword
        activity.telegramManager.setAuthQueryInProgressForTesting(false)
        activity.onBackPressedDispatcher.onBackPressed()
        ShadowLooper.idleMainLooper()

        val waitPassword = activity.telegramManager.authState.value as? AuthState.WaitPassword
        assertNotNull("Back from WaitPasswordRecoveryCode should return to WaitPassword", waitPassword)
        assertEquals("a***@example.com", waitPassword!!.recoveryEmailAddressPattern)
        assertFalse("Activity should not finish when returning to WaitPassword", activity.isFinishing)

        // Re-enter WaitPasswordRecoveryCode and verify RSK also returns to WaitPassword
        setAuthState(activity, recoveryState)
        tvRsk.performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(
            "RSK from WaitPasswordRecoveryCode should return to WaitPassword",
            activity.telegramManager.authState.value is AuthState.WaitPassword,
        )
        assertFalse("Activity should not finish on WaitPasswordRecoveryCode RSK", activity.isFinishing)
    }

    @Test
    fun testWaitEmailAddressRenderingSoftkeysValidationAndEditPhone() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitEmailAddress())

        val etLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        val tvStatus = activity.findViewById<TextView>(R.id.tv_login_status)
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
        val btnResend = activity.findViewById<Button>(R.id.btn_resend_code)
        val btnEditPhone = activity.findViewById<Button>(R.id.btn_edit_phone)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        assertTrue(etLoginInput.hasFocus())
        assertEquals("Symbols", tvLeft.text.toString())
        assertEquals("Send", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())
        assertEquals("Send Code", btnSubmit.text.toString())
        assertEquals(View.GONE, btnResend.visibility)
        assertEquals(View.VISIBLE, btnEditPhone.visibility)

        // Keypad input should be in lower-case T9 mode (key 2 -> 'a')
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertEquals("a", etLoginInput.text.toString())

        // Invalid email must be rejected locally without setting isAuthQueryInProgress
        etLoginInput.setText("invalid-email")
        btnSubmit.performClick()
        assertFalse(activity.telegramManager.isAuthQueryInProgress)
        assertTrue(activity.telegramManager.authState.value is AuthState.WaitEmailAddress)
        assertTrue(tvStatus.text.toString().contains("valid email"))

        // Edit Phone returns cleanly to WaitPhoneNumber
        btnEditPhone.performClick()
        assertTrue(activity.telegramManager.authState.value is AuthState.WaitPhoneNumber)
    }

    @Test
    fun testWaitEmailCodeRenderingMaskedPatternNumericInputAndBack() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(
            activity,
            AuthState.WaitEmailCode(
                emailAddressPattern = "u***@example.com",
                codeLength = 6,
            ),
        )

        val etLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        val tvStatus = activity.findViewById<TextView>(R.id.tv_login_status)
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
        val btnResend = activity.findViewById<Button>(R.id.btn_resend_code)
        val btnEditPhone = activity.findViewById<Button>(R.id.btn_edit_phone)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        assertTrue(tvStatus.text.toString().contains("u***@example.com"))
        assertEquals("Settings", tvLeft.text.toString())
        assertEquals("Verify", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())
        assertEquals("Verify Code", btnSubmit.text.toString())
        assertEquals(View.VISIBLE, btnResend.visibility)
        assertEquals(View.VISIBLE, btnEditPhone.visibility)
        assertEquals(R.id.btn_resend_code, btnSubmit.nextFocusDownId)
        assertEquals(R.id.btn_edit_phone, btnResend.nextFocusDownId)

        // Keypad input must be numeric-only (key 2 -> '2')
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertEquals("2", etLoginInput.text.toString())

        // Late connection init error must not overwrite masked email status line
        activity.telegramManager.setConnectionStateForTesting("Init error")
        ShadowLooper.idleMainLooper()
        assertTrue(tvStatus.text.toString().contains("u***@example.com"))

        // Edit Phone returns cleanly to WaitPhoneNumber
        btnEditPhone.performClick()
        assertTrue(activity.telegramManager.authState.value is AuthState.WaitPhoneNumber)
    }

    @Test
    fun testWaitPhoneNumberLocksNumericModeHidesBadgeAndKeepsZeroPlus() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitPhoneNumber(null))
        val inputContainer = activity.findViewById<LabeledInputView>(R.id.liv_login_input)
        val etLoginInput = inputContainer.editText
        assertEquals(View.GONE, inputContainer.modeView.visibility)

        etLoginInput.setText("")
        etLoginInput.requestFocus()

        // Pressing '#' must not switch phone input into letter mode
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND))
        assertEquals(View.GONE, inputContainer.modeView.visibility)

        val digitKeys =
            listOf(
                KeyEvent.KEYCODE_2,
                KeyEvent.KEYCODE_3,
                KeyEvent.KEYCODE_4,
                KeyEvent.KEYCODE_5,
                KeyEvent.KEYCODE_6,
                KeyEvent.KEYCODE_7,
                KeyEvent.KEYCODE_8,
                KeyEvent.KEYCODE_9,
            )
        digitKeys.forEach { key ->
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        assertEquals("23456789", etLoginInput.text.toString())

        // Key 0 still cycles 0 -> +
        etLoginInput.setText("")
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0))
        assertEquals("+", etLoginInput.text.toString())
    }

    private fun launchLogin(state: AuthState): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).setup().get().also {
            it.window.callback?.onWindowFocusChanged(true)
            setAuthState(it, state)
        }

    @Test
    fun testLoginEditKeysRequireFieldFocusWhileDigitsAutoFocus() {
        val activity = launchLogin(AuthState.WaitPassword(hint = "secret"))
        val etLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        val btnForgot = activity.findViewById<Button>(R.id.btn_forgot_password)

        // Focused input: DPAD_RIGHT commits pending char, falls through when idle, and DEL deletes
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertEquals("aa", etLoginInput.text.toString())
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        assertEquals("a", etLoginInput.text.toString())

        // Unfocused button: DPAD_RIGHT, DEL, and typing ACTION_UP must not steal focus
        btnForgot.requestFocus()
        listOf(
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT),
            KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT),
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL),
            KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL),
            KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2),
        ).forEach { event ->
            activity.dispatchKeyEvent(event)
            assertTrue("Event $event should keep focus on btn_forgot_password", btnForgot.hasFocus())
            assertFalse(etLoginInput.hasFocus())
            assertEquals("a", etLoginInput.text.toString())
        }

        // Digit ACTION_DOWN still auto-focuses etLoginInput and appends text
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertTrue(etLoginInput.hasFocus())
        assertEquals("aa", etLoginInput.text.toString())
    }

    @Test
    fun testRegistrationEditKeysRequireFieldFocusWhileDigitsAutoFocus() {
        val activity = launchLogin(AuthState.WaitRegistration())
        val etFirstName = activity.findViewById<LabeledInputView>(R.id.liv_register_first_name).editText
        val etLastName = activity.findViewById<LabeledInputView>(R.id.liv_register_last_name).editText
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)

        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        val initialFirst = etFirstName.text.toString()
        assertEquals(1, initialFirst.length)

        // Unfocused registration button: DPAD_RIGHT, DEL, and typing ACTION_UP keep button focus
        btnSubmit.requestFocus()
        listOf(
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT),
            KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT),
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL),
            KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL),
            KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_3),
        ).forEach { event ->
            activity.dispatchKeyEvent(event)
            assertTrue("Event $event should keep focus on btn_login_submit", btnSubmit.hasFocus())
            assertFalse(etFirstName.hasFocus())
            assertEquals(initialFirst, etFirstName.text.toString())
        }

        // Digit ACTION_DOWN auto-focuses first name; focused first and last names handle edit keys
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        assertTrue(etFirstName.hasFocus())
        assertEquals(2, etFirstName.text.toString().length)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        assertEquals(initialFirst, etFirstName.text.toString())

        etLastName.requestFocus()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertEquals(2, etLastName.text.toString().length)
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        assertTrue(etLastName.hasFocus())
        assertEquals(1, etLastName.text.toString().length)
    }
}
