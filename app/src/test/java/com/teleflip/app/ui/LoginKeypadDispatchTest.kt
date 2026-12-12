package com.teleflip.app.ui

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.Button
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
        val tvCenter = activity.findViewById<android.widget.TextView>(R.id.tv_softkey_center)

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
}
