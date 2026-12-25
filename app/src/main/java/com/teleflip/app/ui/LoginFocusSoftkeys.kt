package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.telegram.AuthState

/** Host seams back into `MainActivity` for [LoginFocusSoftkeys]. */
interface LoginFocusHost {
    fun loginInput(): EditText?

    fun registerFirstName(): EditText?

    fun registerLastName(): EditText?
}

/**
 * Login-screen focus chain and center-softkey labelling: which
 * login controls are visible, the ordered focusable-control
 * list, the up/down focus chain across visible controls, and
 * the center softkey label/action for the focused control.
 * Extracted verbatim from `MainActivity` (CODE-01 slice 32);
 * the login/register input views stay in `MainActivity`
 * behind [LoginFocusHost].
 */
class LoginFocusSoftkeys(
    private val activity: AppCompatActivity,
    private val host: LoginFocusHost,
) {
    fun isLoginControlVisible(view: View): Boolean {
        var visible = true
        var current: View? = view
        while (current != null && visible) {
            if (current.visibility != View.VISIBLE) {
                visible = false
            } else {
                current = current.parent as? View
            }
        }
        return visible
    }

    fun collectLoginFocusControls(): List<View> =
        listOfNotNull(
            activity.findViewById<Button>(R.id.btn_login_country),
            host.loginInput(),
            host.registerFirstName(),
            host.registerLastName(),
            activity.findViewById<Button>(R.id.btn_paste_login),
            activity.findViewById<Button>(R.id.btn_phone_login),
            activity.findViewById<Button>(R.id.btn_login_submit),
            activity.findViewById<Button>(R.id.btn_resend_code),
            activity.findViewById<Button>(R.id.btn_edit_phone),
            activity.findViewById<Button>(R.id.btn_retry_connection),
            activity.findViewById<Button>(R.id.btn_forgot_password),
            activity.findViewById<Button>(R.id.btn_reset_account),
            activity.findViewById<Button>(R.id.btn_use_sim_number),
            activity.findViewById<Button>(R.id.btn_qr_login),
            activity.findViewById<Button>(R.id.btn_login_proxy),
            activity.findViewById<Button>(R.id.btn_switch_account),
            activity.findViewById<Button>(R.id.btn_config_credentials),
        )

    private fun loginSubmitSoftkeyLabel(state: AuthState): String =
        when (state) {
            is AuthState.WaitCode, is AuthState.WaitEmailCode, is AuthState.WaitPasswordRecoveryCode -> "Verify"
            is AuthState.WaitEmailAddress -> "Send"
            is AuthState.WaitPassword -> "Submit"
            is AuthState.WaitRegistration -> "Register"
            is AuthState.WaitOtherDeviceConfirmation -> "Phone Login"
            else -> "Send"
        }

    private fun loginButtonSoftkeyLabel(viewId: Int?): String? =
        mapOf(
            R.id.btn_login_country to "Country",
            R.id.btn_paste_login to "Paste",
            R.id.btn_phone_login to "Phone Login",
            R.id.btn_resend_code to "Resend",
            R.id.btn_edit_phone to "Edit Phone",
            R.id.btn_retry_connection to "Retry",
            R.id.btn_forgot_password to "Forgot",
            R.id.btn_reset_account to "Reset",
            R.id.btn_use_sim_number to "Use SIM",
            R.id.btn_qr_login to "QR Login",
            R.id.btn_login_proxy to "Proxy",
            R.id.btn_switch_account to "Accounts",
            R.id.btn_config_credentials to "Settings",
        )[viewId]

    fun loginCenterSoftkeyForView(
        focusedView: View?,
        state: AuthState,
        doSubmit: () -> Unit,
    ): Pair<String, () -> Unit> {
        val defaultLabel = loginSubmitSoftkeyLabel(state)
        val defaultAction: () -> Unit =
            if (state is AuthState.WaitOtherDeviceConfirmation) {
                {
                    activity.findViewById<Button>(R.id.btn_phone_login)?.performClick()
                    Unit
                }
            } else {
                doSubmit
            }
        val clickFocused: () -> Unit = {
            focusedView?.performClick()
        }
        val focusedId = focusedView?.id
        val buttonLabel =
            if (focusedId == R.id.btn_login_submit) {
                defaultLabel
            } else {
                loginButtonSoftkeyLabel(focusedId)
            }
        return if (buttonLabel != null) {
            buttonLabel to clickFocused
        } else {
            defaultLabel to defaultAction
        }
    }

    fun updateLoginFocusChain() {
        val allControls = collectLoginFocusControls()
        val visibleControls = mutableListOf<View>()
        for (control in allControls) {
            if (isLoginControlVisible(control)) {
                visibleControls.add(control)
            } else {
                control.nextFocusUpId = View.NO_ID
                control.nextFocusDownId = View.NO_ID
                control.nextFocusForwardId = View.NO_ID
            }
        }
        for (i in visibleControls.indices) {
            val curr = visibleControls[i]
            val prev = visibleControls.getOrNull(i - 1)
            val next = visibleControls.getOrNull(i + 1)
            curr.nextFocusUpId = prev?.id ?: curr.id
            curr.nextFocusDownId = next?.id ?: curr.id
            // TAB (a vendor soft-right code on flip phones) runs
            // TextView's forward focus search, which throws when
            // its target cannot take focus. Point forward only at
            // the next visible, enabled control (or self), never
            // at a disabled submit/resend mid-auth-advance. D-pad
            // up/down keep disabled controls reachable so their
            // state stays inspectable.
            val nextEnabled = visibleControls.drop(i + 1).firstOrNull { it.isEnabled }
            curr.nextFocusForwardId = nextEnabled?.id ?: curr.id
        }
    }
}
