package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.LooperMode

/**
 * Login focus-chain hygiene behind the Dec 24 2026 TAB
 * focus-search crash: forward focus must never target a
 * disabled or hidden login control.
 */
@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class LoginFocusChainTest {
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
}
