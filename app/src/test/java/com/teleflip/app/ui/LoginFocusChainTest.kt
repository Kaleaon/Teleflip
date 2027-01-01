package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLooper

/**
 * Login focus-chain hygiene behind the Dec 24 2026 TAB
 * focus-search crash: forward focus must never target a
 * disabled or hidden login control.
 */
@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class LoginFocusChainTest {
    @Before
    fun setUp() {
        PasscodeManager.disablePasscode(ApplicationProvider.getApplicationContext())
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
    fun forwardChainSkipsDisabledSubmitAndClearsHiddenControls() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        activity.setContentView(R.layout.view_login)
        val etLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
        val btnResend = activity.findViewById<Button>(R.id.btn_resend_code)

        // Submit disables itself ("Sending...") while the auth
        // state advances; TAB forward search from the input
        // must never target it.
        btnSubmit.isEnabled = false
        LoginFocusSoftkeys(
            activity,
            object : LoginFocusHost {
                override fun loginInput() = etLoginInput

                override fun registerFirstName() = null

                override fun registerLastName() = null
            },
        ).updateLoginFocusChain()

        assertFalse(etLoginInput.nextFocusForwardId == btnSubmit.id)
        assertFalse(etLoginInput.nextFocusForwardId == View.NO_ID)
        assertEquals(View.NO_ID, btnResend.nextFocusForwardId)
        assertEquals(View.NO_ID, btnResend.nextFocusDownId)
        controller.pause().stop().destroy()
    }

    @Test
    fun progressToggleRefreshesForwardFocusChain() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            setAuthState(
                activity,
                AuthState.WaitCode(
                    nextDeliveryMethod = "SMS",
                    resendAvailableAtMs = 0L,
                ),
            )

            val etLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
            val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
            val btnResend = activity.findViewById<Button>(R.id.btn_resend_code)
            val btnEditPhone = activity.findViewById<Button>(R.id.btn_edit_phone)

            assertEquals(btnSubmit.id, etLoginInput.nextFocusForwardId)
            assertEquals(btnResend.id, btnSubmit.nextFocusForwardId)
            assertEquals(btnEditPhone.id, btnResend.nextFocusForwardId)

            activity.telegramManager.setAuthQueryInProgressForTesting(true)
            ShadowLooper.idleMainLooper()

            assertFalse(btnSubmit.isEnabled)
            assertFalse(btnResend.isEnabled)
            assertFalse(btnEditPhone.isEnabled)
            assertEquals(etLoginInput.id, etLoginInput.nextFocusForwardId)

            activity.telegramManager.setAuthQueryInProgressForTesting(false)
            ShadowLooper.idleMainLooper()

            assertTrue(btnSubmit.isEnabled)
            assertTrue(btnResend.isEnabled)
            assertTrue(btnEditPhone.isEnabled)
            assertEquals(btnSubmit.id, etLoginInput.nextFocusForwardId)
            assertEquals(btnResend.id, btnSubmit.nextFocusForwardId)
            assertEquals(btnEditPhone.id, btnResend.nextFocusForwardId)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun resendCooldownExpiryRefreshesForwardFocusChainOnlyOnEnableChange() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            var nowMs = 1_000L
            val state =
                AuthState.WaitCode(
                    nextDeliveryMethod = "SMS",
                    resendAvailableAtMs = 5_000L,
                )
            setAuthState(activity, state)

            val etLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText
            val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
            val btnResend = activity.findViewById<Button>(R.id.btn_resend_code)
            val btnEditPhone = activity.findViewById<Button>(R.id.btn_edit_phone)

            val focusSoftkeys =
                LoginFocusSoftkeys(
                    activity,
                    object : LoginFocusHost {
                        override fun loginInput() = etLoginInput

                        override fun registerFirstName() = null

                        override fun registerLastName() = null
                    },
                )
            var refreshCount = 0
            val waitCodeFlow =
                WaitCodeFlow(
                    activity = activity,
                    telegramManager = activity.telegramManager,
                    notify = {},
                    setLoginProgress = {},
                    clockMs = { nowMs },
                    isOnLoginScreen = { true },
                    views =
                        WaitCodeViews(
                            etLoginInput = { etLoginInput },
                            loginInputEngine = { null },
                        ),
                    updateLoginFocusChain = {
                        refreshCount++
                        focusSoftkeys.updateLoginFocusChain()
                    },
                )

            // Start with resend disabled during cooldown; forward focus skips it.
            btnResend.isEnabled = false
            focusSoftkeys.updateLoginFocusChain()
            assertEquals(btnEditPhone.id, btnSubmit.nextFocusForwardId)

            // Another tick while still in cooldown must not rebuild the focus chain.
            nowMs = 2_000L
            waitCodeFlow.updateResendButtonState(btnResend, state, "SMS")
            assertFalse(btnResend.isEnabled)
            assertEquals(0, refreshCount)
            assertEquals(btnEditPhone.id, btnSubmit.nextFocusForwardId)

            // Cooldown expiry enables resend and rebuilds the forward chain to include it.
            nowMs = 6_000L
            waitCodeFlow.updateResendButtonState(btnResend, state, "SMS")
            assertTrue(btnResend.isEnabled)
            assertEquals(1, refreshCount)
            assertEquals(btnResend.id, btnSubmit.nextFocusForwardId)
            assertEquals(btnEditPhone.id, btnResend.nextFocusForwardId)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun registrationSubmitDisablesSubmitAndRefreshesForwardFocusChain() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            setAuthState(activity, AuthState.WaitRegistration(showTermsPopup = false))

            val livFirstName = activity.findViewById<LabeledInputView>(R.id.liv_register_first_name)
            val livLastName = activity.findViewById<LabeledInputView>(R.id.liv_register_last_name)
            val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)

            assertEquals(btnSubmit.id, livLastName.editText.nextFocusForwardId)

            livFirstName.text = "Alice"
            btnSubmit.performClick()

            assertFalse(btnSubmit.isEnabled)
            assertFalse(livLastName.editText.nextFocusForwardId == btnSubmit.id)
            assertEquals(livLastName.editText.id, livLastName.editText.nextFocusForwardId)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun loginDoSubmitRefreshesForwardFocusChainOnDisableAndFallbackReenable() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            setAuthState(
                activity,
                AuthState.WaitCode(
                    nextDeliveryMethod = "SMS",
                    resendAvailableAtMs = 0L,
                ),
            )

            val livLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input)
            val etLoginInput = livLoginInput.editText
            val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)
            val btnResend = activity.findViewById<Button>(R.id.btn_resend_code)

            assertEquals(btnSubmit.id, etLoginInput.nextFocusForwardId)

            livLoginInput.text = "12345"
            btnSubmit.performClick()

            assertFalse(btnSubmit.isEnabled)
            assertFalse(etLoginInput.nextFocusForwardId == btnSubmit.id)
            val targetAfterSubmit = activity.findViewById<View>(etLoginInput.nextFocusForwardId)
            assertTrue(targetAfterSubmit.isEnabled)
            assertEquals(btnResend.id, etLoginInput.nextFocusForwardId)

            // Fallback branch in doSubmit re-enables btnSubmit for unhandled AuthState.Error.
            setAuthState(activity, AuthState.Error("Temporary error"))
            val errorInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input)
            val errorSubmit = activity.findViewById<Button>(R.id.btn_login_submit)

            errorInput.text = "retry"
            errorSubmit.performClick()

            assertTrue(errorSubmit.isEnabled)
            assertEquals(errorSubmit.id, errorInput.editText.nextFocusForwardId)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
