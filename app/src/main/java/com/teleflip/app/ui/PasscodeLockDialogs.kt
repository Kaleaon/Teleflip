package com.teleflip.app.ui

import android.text.InputType
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.security.PasscodeManager

/**
 * Passcode lock dialogs + unlock screen.
 *
 * CODE-01 slice 3 (standards gap list §5): the third extraction out
 * of `MainActivity` — the passcode unlock screen, the dots display,
 * the unlock attempt, and the passcode settings dialogs, moved
 * verbatim. `MainActivity` keeps the passcode entry field and the
 * unlock method itself (the `NavigationInterceptorTest` Robolectric
 * suite reaches both by reflection), the post-unlock continuation,
 * and the host behaviours behind [PasscodeLockHost]; the entry value
 * and the PIN length arrive as lambdas / a value, and the toasts go
 * through [notify]. The section touches `TelegramManager` only
 * through those host behaviours (log-out, auth-state navigation)
 * and the continuation that stays in `MainActivity`, so this class
 * takes no `TelegramManager`. Behaviour unchanged: the same screens,
 * dialogs, `PasscodeManager` calls and toasts; after a successful
 * unlock the pending proxy / share / link / navigation actions run
 * exactly as before.
 */
interface PasscodeLockHost {
    fun navigateToPasscode(render: () -> Unit)

    fun setCurrentScreen(screen: Screen)

    fun showMainOrLogin()

    fun onPasscodeReset()

    fun onUnlocked()
}

class PasscodeLockDialogs(
    private val activity: AppCompatActivity,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val host: PasscodeLockHost,
    private val mainContainer: FrameLayout,
    private val softkeyManager: SoftkeyManager,
    private val getPasscodeEntry: () -> String,
    private val setPasscodeEntry: (String) -> Unit,
    private val passcodePinLength: Int,
) {
    private var tvPasscodeDots: TextView? = null
    private var tvPasscodeError: TextView? = null
    private var btnPasscodeForgot: Button? = null

    fun showPasscodeUnlockScreen() {
        host.navigateToPasscode {
            renderPasscodeUnlockScreen()
        }
    }

    fun renderPasscodeUnlockScreen() {
        commitInputEngines()
        host.setCurrentScreen(Screen.PASSCODE_LOCK)
        mainContainer.removeAllViews()
        val view = LayoutInflater.from(activity).inflate(R.layout.view_passcode_lock, mainContainer, true)

        setPasscodeEntry("")
        tvPasscodeDots = view.findViewById(R.id.tv_passcode_dots)
        tvPasscodeError = view.findViewById(R.id.tv_passcode_error)
        updatePasscodeDotsDisplay()

        val btnForgot = view.findViewById<Button>(R.id.btn_passcode_forgot)
        btnPasscodeForgot = btnForgot
        btnForgot.setOnClickListener {
            showForgotPasscodeDialog()
        }
        btnForgot.setOnFocusChangeListener { _, _ ->
            updateUnlockSoftkeys()
        }

        focusPasscodeDots()

        if (PasscodeManager.canAuthenticate(activity)) {
            PasscodeManager.promptBiometricUnlock(
                activity = activity,
                onSuccess = {
                    tvPasscodeError?.text = ""
                    host.showMainOrLogin()
                },
                onError = { err ->
                    if (err.isNotBlank()) {
                        tvPasscodeError?.text = err
                    }
                },
            )
        }
    }

    fun focusPasscodeDots() {
        tvPasscodeDots?.requestFocus()
        updateUnlockSoftkeys()
    }

    fun focusForgotButton() {
        btnPasscodeForgot?.requestFocus()
        updateUnlockSoftkeys()
    }

    fun isForgotButtonFocused(): Boolean {
        return btnPasscodeForgot?.hasFocus() == true
    }

    fun performForgotClick() {
        btnPasscodeForgot?.performClick()
    }

    private fun updateUnlockSoftkeys() {
        val isForgotFocused = isForgotButtonFocused()
        softkeyManager.update(
            left = "Forgot",
            center = if (isForgotFocused) "Log Out" else "Refresh",
            right = "Clear",
            onLeft = {
                showForgotPasscodeDialog()
            },
            onCenter = {
                if (isForgotButtonFocused()) {
                    performForgotClick()
                } else if (getPasscodeEntry().length == passcodePinLength) {
                    attemptPasscodeUnlock()
                }
            },
            onRight = {
                if (getPasscodeEntry().isNotEmpty()) {
                    setPasscodeEntry(getPasscodeEntry().dropLast(1))
                    updatePasscodeDotsDisplay()
                }
            },
        )
    }

    private fun showForgotPasscodeDialog() {
        var confirmed = false
        AlertDialog.Builder(activity)
            .setTitle("Forgot Passcode?")
            .setMessage("To reset your passcode, you will need to log out and sign in again. All local passcode settings will be cleared.")
            .setPositiveButton("Log Out & Reset") { _, _ ->
                confirmed = true
                host.onPasscodeReset()
            }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener {
                if (!confirmed) {
                    focusPasscodeDots()
                }
            }
            .show()
    }

    fun updatePasscodeDotsDisplay() {
        val dots = StringBuilder()
        for (i in 0 until passcodePinLength) {
            if (i > 0) dots.append("   ")
            if (i < getPasscodeEntry().length) {
                dots.append("●")
            } else {
                dots.append("○")
            }
        }
        tvPasscodeDots?.text = dots.toString()
        val enteredCount = getPasscodeEntry().length
        tvPasscodeDots?.contentDescription = "$enteredCount of $passcodePinLength digits entered"
        if (getPasscodeEntry().isEmpty()) {
            tvPasscodeError?.text = ""
        }
    }

    fun attemptPasscodeUnlock() {
        val unlocked = PasscodeManager.unlock(activity, getPasscodeEntry())
        setPasscodeEntry("")
        if (unlocked) {
            tvPasscodeError?.text = ""
            host.onUnlocked()
        } else {
            updatePasscodeDotsDisplay()
            val errorMsg = "Incorrect PIN. Try again."
            tvPasscodeError?.text = errorMsg
            tvPasscodeError?.announceForAccessibility(errorMsg)
        }
    }

    fun showPasscodeSettingsDialog(onChanged: () -> Unit) {
        commitInputEngines()
        val isEnabled = PasscodeManager.isEnabled(activity)
        val options = mutableListOf<MenuOption>()
        if (!isEnabled) {
            options.add(
                MenuOption(1, "🔒 Enable 4-Digit Passcode") {
                    promptNewPasscode { pin ->
                        PasscodeManager.setPasscode(activity, pin)
                        notify("Passcode lock enabled", false)
                        onChanged()
                    }
                },
            )
        } else {
            options.add(
                MenuOption(1, "🔑 Change Passcode") {
                    promptVerifyCurrentPasscode {
                        promptNewPasscode { pin ->
                            PasscodeManager.setPasscode(activity, pin)
                            notify("Passcode updated successfully", false)
                            onChanged()
                        }
                    }
                },
            )
            val timeoutLabel = PasscodeManager.getAutoLockLabel(activity)
            options.add(
                MenuOption(2, "⏱️ Auto-Lock: $timeoutLabel") {
                    showAutoLockTimeoutDialog {
                        onChanged()
                    }
                },
            )
            options.add(
                MenuOption(3, "🔓 Turn Off Passcode Lock") {
                    promptVerifyCurrentPasscode {
                        PasscodeManager.disablePasscode(activity)
                        notify("Passcode lock disabled", false)
                        onChanged()
                    }
                },
            )
        }
        OptionsMenuDialog(activity, "🔒 Passcode Lock Settings", options).show()
    }

    private fun showAutoLockTimeoutDialog(onChanged: () -> Unit) {
        val options =
            listOf(
                MenuOption(1, "Immediately") {
                    PasscodeManager.setAutoLockTimeoutSeconds(activity, PasscodeManager.TIMEOUT_IMMEDIATE)
                    notify("Auto-lock set to Immediately", false)
                    onChanged()
                },
                MenuOption(2, "After 1 Minute") {
                    PasscodeManager.setAutoLockTimeoutSeconds(activity, PasscodeManager.TIMEOUT_1_MIN)
                    notify("Auto-lock set to 1 minute", false)
                    onChanged()
                },
                MenuOption(3, "After 5 Minutes") {
                    PasscodeManager.setAutoLockTimeoutSeconds(activity, PasscodeManager.TIMEOUT_5_MIN)
                    notify("Auto-lock set to 5 minutes", false)
                    onChanged()
                },
            )
        OptionsMenuDialog(activity, "⏱️ Auto-Lock Timeout", options).show()
    }

    private fun promptVerifyCurrentPasscode(onSuccess: () -> Unit) {
        val input =
            EditText(activity).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                filters = arrayOf(android.text.InputFilter.LengthFilter(passcodePinLength))
                hint = "Current 4-digit PIN"
                setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
                setHintTextColor(ContextCompat.getColor(activity, R.color.text_hint))
                background = ContextCompat.getDrawable(activity, R.drawable.bg_edittext_selector)
                setPadding(24, 20, 24, 20)
            }
        AlertDialog.Builder(activity)
            .setTitle("Enter Current Passcode")
            .setView(input)
            .setPositiveButton("Verify") { _, _ ->
                val pin = input.text.toString().trim()
                if (PasscodeManager.verifyPasscode(activity, pin)) {
                    onSuccess()
                } else {
                    notify("Incorrect passcode", true)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun promptNewPasscode(onSuccess: (String) -> Unit) {
        val input =
            EditText(activity).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                filters = arrayOf(android.text.InputFilter.LengthFilter(passcodePinLength))
                hint = "New 4-digit PIN"
                setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
                setHintTextColor(ContextCompat.getColor(activity, R.color.text_hint))
                background = ContextCompat.getDrawable(activity, R.drawable.bg_edittext_selector)
                setPadding(24, 20, 24, 20)
            }
        AlertDialog.Builder(activity)
            .setTitle("Set 4-Digit Passcode")
            .setView(input)
            .setPositiveButton("Next") { _, _ ->
                val pin = input.text.toString().trim()
                if (pin.length == passcodePinLength) {
                    promptConfirmPasscode(pin, onSuccess)
                } else {
                    notify("Passcode must be exactly 4 digits", true)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun promptConfirmPasscode(
        expectedPin: String,
        onSuccess: (String) -> Unit,
    ) {
        val input =
            EditText(activity).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                filters = arrayOf(android.text.InputFilter.LengthFilter(passcodePinLength))
                hint = "Re-enter 4-digit PIN"
                setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
                setHintTextColor(ContextCompat.getColor(activity, R.color.text_hint))
                background = ContextCompat.getDrawable(activity, R.drawable.bg_edittext_selector)
                setPadding(24, 20, 24, 20)
            }
        AlertDialog.Builder(activity)
            .setTitle("Confirm Passcode")
            .setView(input)
            .setPositiveButton("Confirm") { _, _ ->
                val confirmPin = input.text.toString().trim()
                if (confirmPin == expectedPin) {
                    onSuccess(expectedPin)
                } else {
                    notify("Passcodes do not match", true)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
